package com.eecs3311.productfinder.application;

import com.eecs3311.productfinder.domain.chat.ChatMessage;
import com.eecs3311.productfinder.domain.chat.ChatState;
import com.eecs3311.productfinder.domain.chat.Requirements;

import java.util.List;

/**
 * Chat state after a step. {@code outOfScope} is true when the latest message was unrelated to product
 * search: the state, pending requirements and recommendation are unchanged, and the last history
 * message is the agent's refusal.
 */
public record ChatFlowResponse(
        ChatState state,
        List<ChatMessage> history,
        Requirements requirements,
        String followUpQuestion,
        ProductMatch match,
        String noMatchMessage,
        List<String> constraintsToRelax,
        boolean outOfScope
) {

    public ChatFlowResponse {
        history = List.copyOf(history);
        constraintsToRelax = List.copyOf(constraintsToRelax);
    }

    public ChatFlowResponse(
            ChatState state,
            List<ChatMessage> history,
            Requirements requirements,
            String followUpQuestion,
            ProductMatch match,
            String noMatchMessage,
            List<String> constraintsToRelax
    ) {
        this(state, history, requirements, followUpQuestion, match, noMatchMessage, constraintsToRelax, false);
    }
}
