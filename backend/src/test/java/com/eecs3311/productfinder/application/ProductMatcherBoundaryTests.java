package com.eecs3311.productfinder.application;

import com.eecs3311.productfinder.application.llm.LLMClient;
import com.eecs3311.productfinder.application.llm.LLMRequest;
import com.eecs3311.productfinder.application.llm.LLMResponse;
import com.eecs3311.productfinder.application.llm.SchemaGuidedPromptBuilder;
import com.eecs3311.productfinder.domain.catalog.Listing;
import com.eecs3311.productfinder.domain.catalog.Product;
import com.eecs3311.productfinder.domain.catalog.ProductCategory;
import com.eecs3311.productfinder.domain.catalog.ProductCondition;
import com.eecs3311.productfinder.domain.catalog.Retailer;
import com.eecs3311.productfinder.domain.chat.Requirements;
import com.eecs3311.productfinder.infrastructure.persistence.ProductRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atMostOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Boundary cases for ProductMatcher's hard attribute filter: which catalogue products are
 * eligible to be sent to the model for ranking.
 */
class ProductMatcherBoundaryTests {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ProductSpecSchemaRegistry schemaRegistry = new ProductSpecSchemaRegistry(objectMapper);

    @Test
    void numericSpecificationExactlyAtTheRequiredMinimumIsEligible() {
        Product atMinimum = smartphone(1L, Map.of("storageGb", 128));
        Product belowMinimum = smartphone(2L, Map.of("storageGb", 64));
        Product aboveMinimum = smartphone(3L, Map.of("storageGb", 256));

        List<Long> eligible = eligibleIds(ProductCategory.SMARTPHONE, Map.of("storageGb", 128),
                atMinimum, belowMinimum, aboveMinimum);

        assertThat(eligible).containsExactlyInAnyOrder(1L, 3L);
    }

    @Test
    void decimalSpecificationIsComparedNumericallyNotAsText() {
        Product exact = smartphone(1L, Map.of("displaySizeInches", 6.5));
        Product slightlySmaller = smartphone(2L, Map.of("displaySizeInches", 6.49));

        List<Long> eligible = eligibleIds(ProductCategory.SMARTPHONE, Map.of("displaySizeInches", 6.50),
                exact, slightlySmaller);

        assertThat(eligible).containsExactly(1L);
    }

    @Test
    void textSpecificationMatchesIgnoringCaseButNotPartialText() {
        Product sameNameOtherCase = smartphone(1L, Map.of("operatingSystem", "exampleos"));
        Product longerName = smartphone(2L, Map.of("operatingSystem", "ExampleOS Pro"));

        List<Long> eligible = eligibleIds(ProductCategory.SMARTPHONE, Map.of("operatingSystem", "ExampleOS"),
                sameNameOtherCase, longerName);

        assertThat(eligible).containsExactly(1L);
    }

    @Test
    void listSpecificationRequiresEveryRequestedValue() {
        Product hasBoth = smartphone(1L, Map.of("connectivity", List.of("5G", "Wi-Fi 7")));
        Product hasOne = smartphone(2L, Map.of("connectivity", List.of("5G")));

        List<Long> eligible = eligibleIds(ProductCategory.SMARTPHONE,
                Map.of("connectivity", List.of("5g", "Wi-Fi 7")), hasBoth, hasOne);

        assertThat(eligible).containsExactly(1L);
    }

    @Test
    void requestedShoeSizeOnlyMatchesThatSize() {
        Product size9 = shoe(1L, 9);
        Product size11 = shoe(2L, 11);
        Product size8 = shoe(3L, 8);

        List<Long> eligible = eligibleIds(ProductCategory.FOOTWEAR, Map.of("size", 9, "sizeSystem", "US"),
                size9, size11, size8);

        assertThat(eligible)
                .as("a shopper asking for US size 9 must not be offered larger shoes")
                .containsExactly(1L);
    }

    @Test
    void requestedTrouserWaistOnlyMatchesThatWaist() {
        Product waist32 = trousers(1L, 32);
        Product waist36 = trousers(2L, 36);

        List<Long> eligible = eligibleIds(ProductCategory.CLOTHING_BOTTOM, Map.of("waistInches", 32),
                waist32, waist36);

        assertThat(eligible)
                .as("a shopper asking for a 32-inch waist must not be offered a 36-inch waist")
                .containsExactly(1L);
    }

    @Test
    void requestedTrouserInseamOnlyMatchesThatInseamWhileOtherNumbersStayMinimums() {
        Product inseam30 = trousers(1L, 32, 30);
        Product inseam32 = trousers(2L, 32, 32);

        List<Long> eligible = eligibleIds(ProductCategory.CLOTHING_BOTTOM, Map.of("inseamInches", 30),
                inseam30, inseam32);
        List<Long> phones = eligibleIds(ProductCategory.SMARTPHONE, Map.of("memoryGb", 8),
                smartphone(3L, Map.of("memoryGb", 8)), smartphone(4L, Map.of("memoryGb", 12)));

        assertThat(eligible).containsExactly(1L);
        assertThat(phones).as("memory is still a minimum").containsExactlyInAnyOrder(3L, 4L);
    }

    /** Runs the matcher and returns the product IDs it sent to the model as eligible candidates. */
    private List<Long> eligibleIds(ProductCategory category, Map<String, Object> attributes, Product... catalogue) {
        ProductRepository products = mock(ProductRepository.class);
        when(products.findWithListingsByCategory(category)).thenReturn(List.of(catalogue));
        LLMClient llm = mock(LLMClient.class);
        when(llm.complete(any(LLMRequest.class))).thenAnswer(invocation -> {
            JsonNode input = objectMapper.readTree(
                    invocation.getArgument(0, LLMRequest.class).messages().get(1).content());
            long first = input.get("eligibleCandidates").get(0).get("productId").longValue();
            return new LLMResponse("{\"productId\":%d,\"explanation\":\"Fits.\"}".formatted(first),
                    "test-model", "stop", null);
        });
        ProductMatcher matcher = new ProductMatcher(products, new PriceComparisonService(), schemaRegistry,
                new SchemaGuidedPromptBuilder(schemaRegistry), llm, objectMapper);

        ProductMatchResult result = matcher.match(
                new Requirements(category, null, List.of(), List.of(), List.of(), null, attributes),
                ProfileSettings.unrestricted());

        if (!result.isMatched()) {
            return List.of();
        }
        ArgumentCaptor<LLMRequest> request = ArgumentCaptor.forClass(LLMRequest.class);
        verify(llm, atMostOnce()).complete(request.capture());
        List<Long> ids = new ArrayList<>();
        objectMapper.readTree(request.getValue().messages().get(1).content())
                .get("eligibleCandidates")
                .forEach(candidate -> ids.add(candidate.get("productId").longValue()));
        return ids;
    }

    private Product smartphone(long id, Map<String, Object> overrides) {
        Map<String, Object> attributes = new HashMap<>(Map.of(
                "displaySizeInches", 6.7,
                "resolution", "2400x1080",
                "operatingSystem", "ExampleOS",
                "memoryGb", 8,
                "storageGb", 256,
                "batteryMah", 5000,
                "connectivity", List.of("5G", "Wi-Fi")));
        attributes.putAll(overrides);
        return product(id, ProductCategory.SMARTPHONE, attributes);
    }

    private Product shoe(long id, double size) {
        return product(id, ProductCategory.FOOTWEAR, Map.of(
                "shoeType", "running shoe",
                "size", size,
                "sizeSystem", "US",
                "width", "regular",
                "material", "mesh",
                "closure", "laces",
                "intendedUse", "running"));
    }

    private Product trousers(long id, double waistInches) {
        return trousers(id, waistInches, 32);
    }

    private Product trousers(long id, double waistInches, double inseamInches) {
        return product(id, ProductCategory.CLOTHING_BOTTOM, Map.of(
                "garmentType", "jeans",
                "size", "M",
                "sizeSystem", "US",
                "waistInches", waistInches,
                "inseamInches", inseamInches,
                "fit", "slim",
                "material", "denim",
                "color", "blue"));
    }

    private Product product(long id, ProductCategory category, Map<String, Object> attributes) {
        Product product = new Product("Product " + id, "Brand", "MODEL-" + id, category,
                "Test description", null, attributes);
        setId(product, id);
        Listing listing = new Listing(product, new Retailer("Test retailer"), new BigDecimal("100.00"),
                ProductCondition.NEW, true);
        setId(listing, id + 100);
        return product;
    }

    private static void setId(Object entity, long id) {
        try {
            var field = entity.getClass().getDeclaredField("id");
            field.setAccessible(true);
            field.set(entity, id);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Unable to set test entity id", exception);
        }
    }
}
