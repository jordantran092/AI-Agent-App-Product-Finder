package com.eecs3311.productfinder.cli;

import com.eecs3311.productfinder.application.AgentService;
import com.eecs3311.productfinder.application.ChatFlowResponse;
import com.eecs3311.productfinder.application.ProductAddResult;
import com.eecs3311.productfinder.application.ProductAddStatus;
import com.eecs3311.productfinder.application.ProductMatch;
import com.eecs3311.productfinder.application.ProductService;
import com.eecs3311.productfinder.application.ProfileService;
import com.eecs3311.productfinder.application.SavedListService;
import com.eecs3311.productfinder.application.SavedProductWorkflowService;
import com.eecs3311.productfinder.application.auth.AuthService;
import com.eecs3311.productfinder.domain.catalog.OfferSnapshot;
import com.eecs3311.productfinder.domain.catalog.Product;
import com.eecs3311.productfinder.domain.catalog.ProductCondition;
import com.eecs3311.productfinder.domain.chat.ChatState;
import com.eecs3311.productfinder.domain.user.User;
import com.eecs3311.productfinder.infrastructure.persistence.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Drives the CLI's chat loop through stdin to check the /save command. */
class ProductFinderCliTests {

    private static final long USER_ID = 7L;
    private static final long PRODUCT_ID = 42L;

    private final AgentService agentService = mock(AgentService.class);
    private final SavedProductWorkflowService workflowService = mock(SavedProductWorkflowService.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final ProductFinderCli cli = new ProductFinderCli(
            mock(AuthService.class), userRepository, agentService, workflowService,
            mock(ProductService.class), mock(ProfileService.class), mock(SavedListService.class),
            "http://localhost:5173");

    private InputStream originalIn;
    private PrintStream originalOut;
    private final ByteArrayOutputStream output = new ByteArrayOutputStream();

    @BeforeEach
    void signedInUser() {
        User user = mock(User.class);
        when(user.getId()).thenReturn(USER_ID);
        when(user.getUsername()).thenReturn("shopper");
        when(userRepository.findByUsernameIgnoreCase("shopper")).thenReturn(Optional.of(user));
        originalIn = System.in;
        originalOut = System.out;
    }

    @AfterEach
    void restoreStreams() {
        System.setIn(originalIn);
        System.setOut(originalOut);
    }

    @Test
    void saveStoresThePresentedRecommendation() {
        ProductMatch match = presentedMatch();
        when(agentService.current(USER_ID)).thenReturn(response(ChatState.PRESENTING, match));
        when(workflowService.saveRecommendation(USER_ID, PRODUCT_ID))
                .thenReturn(new ProductAddResult(ProductAddStatus.ADDED, match.product(), null));

        String printed = runChat("/save");

        verify(workflowService).saveRecommendation(USER_ID, PRODUCT_ID);
        assertThat(printed)
                .contains("Type /save to add it to your saved list")
                .contains("Product added to your saved list");
    }

    @Test
    void aBlankLineSeparatesEachReplyFromTheNextPrompt() {
        ProductMatch match = presentedMatch();
        when(agentService.current(USER_ID)).thenReturn(response(ChatState.PRESENTING, match));
        when(workflowService.saveRecommendation(USER_ID, PRODUCT_ID))
                .thenReturn(new ProductAddResult(ProductAddStatus.ADDED, match.product(), null));
        String nl = System.lineSeparator();

        String printed = runChat("/save");

        assertThat(printed)
                .contains("Signed in as shopper." + nl + nl + "price-agent> ")
                .contains("Product added to your saved list" + nl + nl + "chat> ");
    }

    @Test
    void saveReportsAProductThatIsAlreadySaved() {
        ProductMatch match = presentedMatch();
        when(agentService.current(USER_ID)).thenReturn(response(ChatState.PRESENTING, match));
        when(workflowService.saveRecommendation(USER_ID, PRODUCT_ID))
                .thenReturn(new ProductAddResult(ProductAddStatus.ALREADY_SAVED, match.product(), null));

        assertThat(runChat("/SAVE")).contains("Product is already in your saved list");
    }

    @Test
    void saveWithoutARecommendationDoesNothing() {
        when(agentService.current(USER_ID)).thenReturn(response(ChatState.GATHERING, null));

        String printed = runChat("/save");

        verify(workflowService, never()).saveRecommendation(anyLong(), anyLong());
        assertThat(printed)
                .contains("There is no recommendation to save yet.")
                .doesNotContain("Type /save");
    }

    private static final String HINT_LINE = "ASSISTANT: /confirm, /cancel, or clarify your requirements";

    @Test
    void theFirstConfirmationShowsTheHint() {
        when(agentService.current(USER_ID)).thenReturn(response(ChatState.GATHERING, null));
        when(agentService.handleMessage(USER_ID, "I need a laptop."))
                .thenReturn(response(ChatState.CONFIRMING, null));

        assertThat(hintCount(runChat("I need a laptop."))).isEqualTo(1);
    }

    @Test
    void everyLaterReplyWhileConfirmingShowsTheHintAgain() {
        when(agentService.current(USER_ID)).thenReturn(response(ChatState.CONFIRMING, null));
        when(agentService.handleMessage(USER_ID, "Make it under $900."))
                .thenReturn(response(ChatState.CONFIRMING, null));

        // Once when chat opens in CONFIRMING, once after the correction.
        assertThat(hintCount(runChat("Make it under $900."))).isEqualTo(2);
    }

    @Test
    void noHintOnceTheMessageLeavesConfirmation() {
        when(agentService.current(USER_ID)).thenReturn(response(ChatState.CONFIRMING, null));
        when(agentService.handleMessage(USER_ID, "Actually I want something else."))
                .thenReturn(response(ChatState.GATHERING, null));

        // Only the one shown when chat opens in CONFIRMING.
        assertThat(hintCount(runChat("Actually I want something else."))).isEqualTo(1);
    }

    @Test
    void noHintOutsideConfirmation() {
        when(agentService.current(USER_ID)).thenReturn(response(ChatState.GATHERING, null));
        when(agentService.handleMessage(USER_ID, "I need something good."))
                .thenReturn(response(ChatState.GATHERING, null));

        assertThat(hintCount(runChat("I need something good."))).isZero();
    }

    @Test
    void textMixedWithACommandIsNotRunAndShowsTheHint() {
        when(agentService.current(USER_ID)).thenReturn(response(ChatState.CONFIRMING, null));

        String printed = runChat("The requirements look right. /confirm");

        verify(agentService, never()).confirmRequirements(anyLong());
        verify(agentService, never()).handleMessage(anyLong(), org.mockito.ArgumentMatchers.anyString());
        // Once when chat opens in CONFIRMING, once as the reply to the invalid input.
        assertThat(hintCount(printed)).isEqualTo(2);
    }

    private static int hintCount(String printed) {
        return printed.split(java.util.regex.Pattern.quote(HINT_LINE), -1).length - 1;
    }

    /** Signs in, opens chat, sends one chat line, then leaves. Returns everything printed. */
    private String runChat(String chatLine) {
        String script = String.join("\n", "login", "shopper", "a-test-password", "chat", chatLine, "/back", "exit", "");
        System.setIn(new ByteArrayInputStream(script.getBytes(StandardCharsets.UTF_8)));
        System.setOut(new PrintStream(output, true, StandardCharsets.UTF_8));
        cli.run();
        return output.toString(StandardCharsets.UTF_8);
    }

    private ProductMatch presentedMatch() {
        Product product = mock(Product.class);
        when(product.getId()).thenReturn(PRODUCT_ID);
        when(product.getName()).thenReturn("Orion Phone");
        when(product.getModel()).thenReturn("OR-1");
        var listing = mock(com.eecs3311.productfinder.domain.catalog.Listing.class, RETURNS_DEEP_STUBS);
        when(listing.getPrice()).thenReturn(new BigDecimal("499.00"));
        when(listing.getRetailer().getName()).thenReturn("Best Buy");
        return new ProductMatch(product, listing, "Good value",
                new OfferSnapshot("Best Buy", new BigDecimal("499.00"), ProductCondition.NEW));
    }

    private static ChatFlowResponse response(ChatState state, ProductMatch match) {
        return new ChatFlowResponse(state, List.of(), null, null, match, null, List.of());
    }
}
