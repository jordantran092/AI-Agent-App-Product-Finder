package com.eecs3311.productfinder.application;

import com.eecs3311.productfinder.domain.chat.Requirements;

import java.util.Objects;

/**
 * Outcome of requirements extraction: exactly one of READY (requirements), FOLLOW_UP (a question),
 * or OUT_OF_SCOPE (the latest message is unrelated to product search).
 */
public record RequirementsExtractionResult(Requirements requirements, String followUpQuestion, boolean outOfScope) {

    public RequirementsExtractionResult {
        int outcomes = (requirements != null ? 1 : 0) + (followUpQuestion != null ? 1 : 0) + (outOfScope ? 1 : 0);
        if (outcomes != 1) {
            throw new IllegalArgumentException(
                    "Exactly one of requirements, followUpQuestion or outOfScope is required");
        }
        if (followUpQuestion != null && followUpQuestion.isBlank()) {
            throw new IllegalArgumentException("followUpQuestion must not be blank");
        }
    }

    public static RequirementsExtractionResult ready(Requirements requirements) {
        return new RequirementsExtractionResult(Objects.requireNonNull(requirements), null, false);
    }

    public static RequirementsExtractionResult followUp(String question) {
        return new RequirementsExtractionResult(null, question, false);
    }

    public static RequirementsExtractionResult unrelated() {
        return new RequirementsExtractionResult(null, null, true);
    }

    public boolean isReady() {
        return requirements != null;
    }
}
