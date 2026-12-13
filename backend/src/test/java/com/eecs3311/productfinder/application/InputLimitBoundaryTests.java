package com.eecs3311.productfinder.application;

import com.eecs3311.productfinder.application.review.ReviewAnalyzer;
import com.eecs3311.productfinder.domain.chat.ChatState;
import com.eecs3311.productfinder.infrastructure.InMemorySessionStore;
import com.eecs3311.productfinder.infrastructure.persistence.ListingRepository;
import com.eecs3311.productfinder.infrastructure.persistence.ProductRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Text length limits on user input, tested on both sides of each limit:
 * chat messages (AgentService, 4000), buy-or-wait urgency (AgentService, 200),
 * product names (SavedProductWorkflowService, 200) and notes (SavedProductWorkflowService, 4000).
 */
class InputLimitBoundaryTests {

    private final RequirementsExtractor extractor = mock(RequirementsExtractor.class);
    private final AgentService agent = agentService(extractor);

    @Test
    void chatMessageOfExactly4000CharactersIsAcceptedAnd4001IsRejectedBeforeTheModelIsCalled() {
        when(extractor.extract(any(), any())).thenReturn(RequirementsExtractionResult.followUp("Which category?"));

        ChatFlowResponse accepted = agent.handleMessage(1, "x".repeat(4000));

        assertThat(accepted.state()).isEqualTo(ChatState.GATHERING);
        assertThatIllegalArgumentException().isThrownBy(() -> agent.handleMessage(2, "x".repeat(4001)))
                .withMessageContaining("1 to 4000 characters");
        verify(extractor, org.mockito.Mockito.times(1)).extract(any(), any());
    }

    @Test
    void emptyBlankAndMissingChatMessagesAreRejected() {
        assertThatIllegalArgumentException().isThrownBy(() -> agent.handleMessage(1, ""));
        assertThatIllegalArgumentException().isThrownBy(() -> agent.handleMessage(1, "   \t\n"));
        assertThatIllegalArgumentException().isThrownBy(() -> agent.handleMessage(1, null));
        verify(extractor, never()).extract(any(), any());
    }

    @Test
    void urgencyOf200CharactersPassesValidationAnd201IsRejected() {
        // 200 characters passes the length check and then fails only because nothing has been recommended yet.
        assertThatIllegalStateException().isThrownBy(() -> agent.recommend(1, "u".repeat(200)))
                .withMessageContaining("PRESENTING");
        assertThatIllegalArgumentException().isThrownBy(() -> agent.recommend(1, "u".repeat(201)))
                .withMessageContaining("1 to 200 characters");
        assertThatIllegalArgumentException().isThrownBy(() -> agent.recommend(1, " "));
    }

    @Test
    void productNameOf200CharactersIsSearchedAnd201IsRejected() {
        ProductRepository products = mock(ProductRepository.class);
        when(products.findByNameIgnoreCaseOrderByIdAsc(anyString())).thenReturn(List.of());
        AgentService suggestions = mock(AgentService.class);
        when(suggestions.suggestSimilar(anyString())).thenReturn(Optional.empty());
        SavedProductWorkflowService workflow = workflow(products, mock(SavedListService.class), suggestions);

        ProductAddResult result = workflow.addOrSuggest(1, "p".repeat(200));

        assertThat(result.status()).isEqualTo(ProductAddStatus.NOT_FOUND);
        assertThatIllegalArgumentException().isThrownBy(() -> workflow.addOrSuggest(1, "p".repeat(201)))
                .withMessageContaining("1 to 200 characters");
        assertThatIllegalArgumentException().isThrownBy(() -> workflow.addOrSuggest(1, "  "));
        verify(products, org.mockito.Mockito.times(1)).findByNameIgnoreCaseOrderByIdAsc(anyString());
    }

    @Test
    void noteOfExactly4000CharactersIsSavedUnchanged() {
        SavedListService savedLists = mock(SavedListService.class);
        SavedProductWorkflowService workflow = workflow(mock(ProductRepository.class), savedLists,
                mock(AgentService.class));
        String note = "n".repeat(4000);

        NoteSaveResult result = workflow.saveNote(1, 2, note);

        assertThat(result.sanitized()).isFalse();
        verify(savedLists).saveNote(1, 2, note);
    }

    @Test
    void emptyNoteClearsTheSavedNote() {
        SavedListService savedLists = mock(SavedListService.class);
        SavedProductWorkflowService workflow = workflow(mock(ProductRepository.class), savedLists,
                mock(AgentService.class));

        workflow.saveNote(1, 2, "");

        verify(savedLists).saveNote(1, 2, null);
    }

    private static AgentService agentService(RequirementsExtractor extractor) {
        ProfileService profiles = mock(ProfileService.class);
        when(profiles.get(anyLong())).thenReturn(ProfileSettings.unrestricted());
        return new AgentService(new InMemorySessionStore(), profiles, extractor, mock(ProductMatcher.class),
                mock(PriceHistoryService.class), mock(BuyWaitAdvisor.class), mock(ListingRepository.class),
                mock(ProductRepository.class), mock(SimilarProductSuggester.class));
    }

    private static SavedProductWorkflowService workflow(ProductRepository products, SavedListService savedLists,
                                                        AgentService agentService) {
        return new SavedProductWorkflowService(products, savedLists, agentService, mock(ProductService.class),
                mock(ReviewAnalyzer.class));
    }
}
