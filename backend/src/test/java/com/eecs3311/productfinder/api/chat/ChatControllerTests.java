package com.eecs3311.productfinder.api.chat;

import com.eecs3311.productfinder.application.AgentService;
import com.eecs3311.productfinder.application.BuyWaitDecision;
import com.eecs3311.productfinder.application.BuyWaitRecommendation;
import com.eecs3311.productfinder.application.ChatFlowResponse;
import com.eecs3311.productfinder.application.llm.LLMConfigurationException;
import com.eecs3311.productfinder.application.llm.LLMProviderException;
import com.eecs3311.productfinder.application.llm.LLMUnavailableException;
import com.eecs3311.productfinder.domain.chat.ChatState;
import com.eecs3311.productfinder.domain.chat.RequirementsValidationException;
import com.eecs3311.productfinder.domain.user.User;
import com.eecs3311.productfinder.infrastructure.persistence.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.stream.Stream;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP layer of the chat API: ChatController routing, request validation, authentication,
 * and ChatExceptionHandler's mapping of agent failures to status codes. AgentService is mocked.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:chat_controller_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password="
})
@AutoConfigureMockMvc
class ChatControllerTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @MockitoBean
    private AgentService agentService;

    private String username;
    private long userId;

    @BeforeEach
    void createSignedInUser() {
        username = "chat-" + System.nanoTime();
        userId = userRepository.saveAndFlush(new User(username, "test-password-hash")).getId();
    }

    @Test
    void chatRequiresSignIn() throws Exception {
        mockMvc.perform(post("/api/chat/messages").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"laptop\"}"))
                .andExpect(status().isUnauthorized());
        verify(agentService, never()).handleMessage(anyLong(), anyString());
    }

    @Test
    void postedMessageGoesToTheSignedInUsersConversation() throws Exception {
        when(agentService.handleMessage(userId, "I need a laptop")).thenReturn(followUp("What is your budget?"));

        mockMvc.perform(signedIn(post("/api/chat/messages"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"I need a laptop\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("GATHERING"))
                .andExpect(jsonPath("$.followUpQuestion").value("What is your budget?"));
        verify(agentService).handleMessage(userId, "I need a laptop");
    }

    @Test
    void messageOf4000CharactersIsAcceptedAnd4001IsRejectedBeforeReachingTheAgent() throws Exception {
        String atLimit = "x".repeat(4000);
        when(agentService.handleMessage(userId, atLimit)).thenReturn(followUp("Which category?"));

        mockMvc.perform(signedIn(post("/api/chat/messages"))
                        .contentType(MediaType.APPLICATION_JSON).content(textBody(atLimit)))
                .andExpect(status().isOk());
        mockMvc.perform(signedIn(post("/api/chat/messages"))
                        .contentType(MediaType.APPLICATION_JSON).content(textBody("x".repeat(4001))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Request validation failed"))
                .andExpect(jsonPath("$.fields.text").exists());
        verify(agentService, never()).handleMessage(userId, "x".repeat(4001));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"text\":\"\"}", "{\"text\":\"   \"}", "{}"})
    void blankOrMissingMessageIsRejected(String body) throws Exception {
        mockMvc.perform(signedIn(post("/api/chat/messages"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.text").exists());
        verify(agentService, never()).handleMessage(anyLong(), anyString());
    }

    @Test
    void confirmCancelAndRetryEachCallTheirAgentStep() throws Exception {
        when(agentService.confirmRequirements(userId)).thenReturn(followUp("confirmed"));
        when(agentService.cancelConfirmation(userId)).thenReturn(followUp("cancelled"));
        when(agentService.retryMatch(userId)).thenReturn(followUp("retried"));

        mockMvc.perform(signedIn(post("/api/chat/confirm")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.followUpQuestion").value("confirmed"));
        mockMvc.perform(signedIn(post("/api/chat/cancel")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.followUpQuestion").value("cancelled"));
        mockMvc.perform(signedIn(post("/api/chat/retry")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.followUpQuestion").value("retried"));
    }

    @Test
    void buyOrWaitReturnsTheDecisionAndRejectsUrgencyOver200Characters() throws Exception {
        when(agentService.recommend(userId, "within a week"))
                .thenReturn(new BuyWaitRecommendation(BuyWaitDecision.BUY_NOW, "Lowest recorded price.", null));

        mockMvc.perform(signedIn(post("/api/chat/buy-or-wait"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"urgency\":\"within a week\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("BUY_NOW"))
                .andExpect(jsonPath("$.reason").value("Lowest recorded price."));
        mockMvc.perform(signedIn(post("/api/chat/buy-or-wait"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"urgency\":\"%s\"}".formatted("u".repeat(201))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.urgency").exists());
    }

    static Stream<Arguments> agentFailures() {
        return Stream.of(
                Arguments.of(new IllegalStateException("Expected chat state CONFIRMING but was GATHERING"), 409),
                Arguments.of(new IllegalArgumentException("Message must contain 1 to 4000 characters"), 400),
                Arguments.of(new LLMUnavailableException("The language model is unavailable", null), 503),
                Arguments.of(new LLMConfigurationException("DEEPSEEK_API_KEY is required"), 503),
                Arguments.of(new LLMProviderException("DeepSeek rejected the request"), 502),
                Arguments.of(new RequirementsValidationException(List.of("category is required")), 502)
        );
    }

    @ParameterizedTest
    @MethodSource("agentFailures")
    void agentFailuresMapToStatusCodesWithTheirMessage(RuntimeException failure, int expectedStatus)
            throws Exception {
        when(agentService.confirmRequirements(userId)).thenThrow(failure);

        mockMvc.perform(signedIn(post("/api/chat/confirm")))
                .andExpect(status().is(expectedStatus))
                .andExpect(jsonPath("$.error").value(failure.getMessage()));
    }

    private MockHttpServletRequestBuilder signedIn(MockHttpServletRequestBuilder request) {
        return request.with(user(username)).with(csrf());
    }

    private static String textBody(String text) {
        return "{\"text\":\"%s\"}".formatted(text);
    }

    private static ChatFlowResponse followUp(String question) {
        return new ChatFlowResponse(ChatState.GATHERING, List.of(), null, question, null, null, List.of());
    }
}
