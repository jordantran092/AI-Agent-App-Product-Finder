package com.eecs3311.productfinder.application;

import com.eecs3311.productfinder.domain.catalog.Listing;
import com.eecs3311.productfinder.domain.catalog.Product;
import com.eecs3311.productfinder.domain.catalog.ProductCategory;
import com.eecs3311.productfinder.domain.catalog.ProductCondition;
import com.eecs3311.productfinder.domain.catalog.Retailer;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Price limits in PriceComparisonService are inclusive, to the cent. */
class PriceComparisonBoundaryTests {

    private final PriceComparisonService service = new PriceComparisonService();

    @Test
    void listingPricedExactlyAtTheProfileBudgetIsEligibleAndOneCentOverIsNot() {
        Product atBudget = productWithListing("250.00");
        Product overBudget = productWithListing("250.01");
        ProfileSettings profile = new ProfileSettings(new BigDecimal("250.00"), Set.of(), Set.of());

        assertThat(service.bestListing(atBudget, profile)).isPresent();
        assertThat(service.bestListing(overBudget, profile)).isEmpty();
    }

    @Test
    void listingPricedExactlyAtTheRequestedMaximumIsEligibleAndOneCentOverIsNot() {
        ProfileSettings unrestricted = ProfileSettings.unrestricted();
        BigDecimal maximum = new BigDecimal("1000");

        assertThat(service.bestListing(productWithListing("1000.00"), unrestricted, maximum, null)).isPresent();
        assertThat(service.bestListing(productWithListing("1000.01"), unrestricted, maximum, null)).isEmpty();
    }

    @Test
    void stricterOfProfileBudgetAndRequestedMaximumApplies() {
        Product product = productWithListing("300.00");

        assertThat(service.bestListing(product,
                new ProfileSettings(new BigDecimal("500.00"), Set.of(), Set.of()),
                new BigDecimal("299.99"), null)).isEmpty();
        assertThat(service.bestListing(product,
                new ProfileSettings(new BigDecimal("299.99"), Set.of(), Set.of()),
                new BigDecimal("500.00"), null)).isEmpty();
    }

    @Test
    void zeroPriceIsEligibleButNegativePriceIsIgnored() {
        Product product = new Product("Phone", "Example", "EX-1", ProductCategory.SMARTPHONE, "Synthetic", null,
                Map.of());
        new Listing(product, new Retailer("Data error"), new BigDecimal("-0.01"), ProductCondition.NEW, true);
        Listing free = new Listing(product, new Retailer("Giveaway"), new BigDecimal("0.00"),
                ProductCondition.NEW, true);

        assertThat(service.bestListing(product, ProfileSettings.unrestricted())).contains(free);
    }

    @Test
    void productWithNoListingsHasNoBestPrice() {
        Product product = new Product("Phone", "Example", "EX-1", ProductCategory.SMARTPHONE, "Synthetic", null,
                Map.of());

        assertThat(service.bestListing(product, ProfileSettings.unrestricted())).isEmpty();
    }

    private static Product productWithListing(String price) {
        Product product = new Product("Phone", "Example", "EX-1", ProductCategory.SMARTPHONE, "Synthetic", null,
                Map.of());
        new Listing(product, new Retailer("Retailer"), new BigDecimal(price), ProductCondition.NEW, true);
        return product;
    }
}
