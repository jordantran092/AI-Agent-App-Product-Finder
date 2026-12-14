package com.eecs3311.productfinder.application;

import com.eecs3311.productfinder.application.llm.LLMOutputSchema;
import com.eecs3311.productfinder.application.llm.LLMResponseValidationException;
import com.eecs3311.productfinder.application.llm.StructuredOutputValidator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The real extraction schema accepts the new OUT_OF_SCOPE answer and still rejects malformed ones. */
class RequirementsExtractionSchemaTests {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final LLMOutputSchema schema = new LLMOutputSchema("category-requirements-extraction",
            new ProductSpecSchemaRegistry(objectMapper).requirementsExtractionSchema());
    private final StructuredOutputValidator validator = new StructuredOutputValidator(objectMapper);

    @Test
    void outOfScopeAnswerIsValid() {
        assertThatCode(() -> validator.validate("{\"status\":\"OUT_OF_SCOPE\"}", schema)).doesNotThrowAnyException();
    }

    @Test
    void outOfScopeAnswerWithExtraFieldsIsRejected() {
        assertThatThrownBy(() -> validator.validate(
                "{\"status\":\"OUT_OF_SCOPE\",\"note\":\"trade-offs\"}", schema))
                .isInstanceOf(LLMResponseValidationException.class);
    }

    @Test
    void followUpAnswerIsStillValid() {
        assertThatCode(() -> validator.validate(
                "{\"status\":\"FOLLOW_UP\",\"followUpQuestion\":\"Which category?\"}", schema))
                .doesNotThrowAnyException();
    }
}
