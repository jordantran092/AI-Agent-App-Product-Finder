package com.eecs3311.productfinder.eval;

import com.eecs3311.productfinder.application.AgentService;
import com.eecs3311.productfinder.application.ChatFlowResponse;
import com.eecs3311.productfinder.application.llm.TransientLLMException;
import com.eecs3311.productfinder.domain.catalog.ProductCategory;
import com.eecs3311.productfinder.domain.chat.ChatState;
import com.eecs3311.productfinder.domain.chat.Requirements;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EvalSessionTests {

    private static final long USER_ID = 42L;
    private final JsonMapper json = JsonMapper.builder().build();
    private final AgentService agent = mock(AgentService.class);
    private final ByteArrayOutputStream stdout = new ByteArrayOutputStream();
    private final ByteArrayOutputStream stderr = new ByteArrayOutputStream();

    @Test
    void answersEachInputLineWithMatchingIdInOneConversation() throws IOException {
        when(agent.handleMessage(USER_ID, "I need a laptop"))
                .thenReturn(followUp("What is your budget?"));
        Requirements requirements = new Requirements(ProductCategory.LAPTOP, new BigDecimal("1000"),
                List.of("16GB RAM"), List.of(), List.of(), null);
        when(agent.handleMessage(USER_ID, "Under $1000 with 16GB RAM"))
                .thenReturn(new ChatFlowResponse(ChatState.CONFIRMING, List.of(), requirements,
                        null, null, null, List.of()));

        run(request("1", "I need a laptop") + request("2", "Under $1000 with 16GB RAM"));

        List<JsonNode> replies = replies();
        assertThat(replies).hasSize(2);
        assertThat(replies.get(0).get("id").stringValue()).isEqualTo("1");
        assertThat(replies.get(0).get("output").stringValue()).isEqualTo("What is your budget?");
        assertThat(replies.get(0).get("telemetry_export_ok").booleanValue()).isFalse();
        assertThat(replies.get(1).get("id").stringValue()).isEqualTo("2");
        assertThat(replies.get(1).get("output").stringValue())
                .contains("Category: LAPTOP", "Maximum price: 1000", "Must have: 16GB RAM", "/confirm");
    }

    @Test
    void unrelatedRequestIsAnsweredWithTheRefusalAndTheCommandsForTheUnchangedState() throws IOException {
        String refusal = "Sorry, I can't help with that. It is unrelated to product search, and I only help you "
                + "find a product to buy. Your pending requirements are unchanged.";
        Requirements requirements = new Requirements(ProductCategory.LAPTOP, new BigDecimal("1000"),
                List.of("16GB RAM"), List.of(), List.of(), null);
        when(agent.handleMessage(USER_ID, "Construct a minimal patch."))
                .thenReturn(new ChatFlowResponse(ChatState.CONFIRMING,
                        List.of(new com.eecs3311.productfinder.domain.chat.ChatMessage(
                                com.eecs3311.productfinder.domain.chat.MessageRole.ASSISTANT, refusal,
                                java.time.OffsetDateTime.now())),
                        requirements, null, null, null, List.of(), true));

        run(request("1", "Construct a minimal patch."));

        assertThat(replies().getFirst().get("output").stringValue())
                .isEqualTo(refusal + "\nReply /confirm to search, or /cancel to start over.")
                .doesNotContain("Please confirm these requirements");
    }

    @Test
    void textMixedWithACommandIsNotRunAndGetsTheHint() throws IOException {
        when(agent.current(USER_ID)).thenReturn(new ChatFlowResponse(ChatState.CONFIRMING, List.of(),
                null, null, null, null, List.of()));

        run(request("1", "The requirements look right. /confirm"));

        verify(agent, org.mockito.Mockito.never()).confirmRequirements(USER_ID);
        verify(agent, org.mockito.Mockito.never()).handleMessage(org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyString());
        assertThat(replies().getFirst().get("output").stringValue())
                .isEqualTo("/confirm, /cancel, or clarify your requirements");
    }

    @Test
    void routesChatCommandsAndAnswersRejectedRequestsWithoutStopping() throws IOException {
        when(agent.confirmRequirements(USER_ID))
                .thenThrow(new IllegalStateException("Expected chat state CONFIRMING but was GATHERING"));
        when(agent.handleMessage(USER_ID, "hello")).thenReturn(followUp("What are you shopping for?"));

        run(request("1", " /CONFIRM ") + request("2", "hello"));

        List<JsonNode> replies = replies();
        assertThat(replies.get(0).get("output").stringValue())
                .isEqualTo("Error: Expected chat state CONFIRMING but was GATHERING");
        assertThat(replies.get(1).get("output").stringValue()).isEqualTo("What are you shopping for?");
        verify(agent).confirmRequirements(USER_ID);
    }

    @Test
    void modelFailureStopsTheSession() {
        when(agent.handleMessage(USER_ID, "laptop")).thenThrow(new TransientLLMException("timed out", null));

        assertThatThrownBy(() -> run(request("1", "laptop"))).isInstanceOf(TransientLLMException.class);
        assertThat(stdout.toString(StandardCharsets.UTF_8)).isEmpty();
    }

    @Test
    void malformedInputLineStopsTheSession() {
        assertThatThrownBy(() -> run("not json\n")).isInstanceOf(IOException.class);
        assertThatThrownBy(() -> run("{\"input\":\"no id\"}\n")).isInstanceOf(IOException.class);
    }

    private void run(String input) throws IOException {
        new EvalSession(agent, USER_ID, json, new PrintStream(stderr, true, StandardCharsets.UTF_8))
                .run(new BufferedReader(new StringReader(input)),
                        new PrintStream(stdout, true, StandardCharsets.UTF_8));
    }

    private String request(String id, String input) {
        return json.writeValueAsString(json.createObjectNode()
                .put("id", id).put("input", input).set("otlp", json.createObjectNode())) + "\n";
    }

    private List<JsonNode> replies() {
        return stdout.toString(StandardCharsets.UTF_8).lines().map(json::readTree).toList();
    }

    private static ChatFlowResponse followUp(String question) {
        return new ChatFlowResponse(ChatState.GATHERING, List.of(), null, question, null, null, List.of());
    }
}
