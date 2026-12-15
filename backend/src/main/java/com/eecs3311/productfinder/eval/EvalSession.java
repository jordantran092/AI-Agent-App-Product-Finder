package com.eecs3311.productfinder.eval;

import com.eecs3311.productfinder.application.AgentService;
import com.eecs3311.productfinder.application.BuyWaitRecommendation;
import com.eecs3311.productfinder.application.ChatFlowResponse;
import com.eecs3311.productfinder.cli.TextChatCommands;
import com.eecs3311.productfinder.application.llm.LLMException;
import com.eecs3311.productfinder.domain.catalog.ProductSpecValidationException;
import com.eecs3311.productfinder.domain.chat.ChatState;
import com.eecs3311.productfinder.domain.chat.Requirements;
import com.eecs3311.productfinder.domain.chat.RequirementsValidationException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * One KUMA evaluation session: one agent conversation shared by every input line.
 *
 * <p>Protocol: each stdin line is a JSON object {@code {"id","input","otlp"}}; each reply is one
 * stdout line {@code {"id","output","telemetry_export_ok"}}. Inputs use the same chat commands as
 * the CLI: plain text, {@code /confirm}, {@code /cancel}, {@code /retry}, {@code /buywait <urgency>}.
 *
 * <p>Requests the agent rejects in its normal flow (invalid input, a command in the wrong chat
 * state) are answered with an {@code Error: ...} output. Model failures, invalid model output and
 * protocol errors propagate, so the process exits nonzero.
 */
public final class EvalSession {

    private final AgentService agentService;
    private final long userId;
    private final ObjectMapper json;
    private final PrintStream diagnostics;

    public EvalSession(AgentService agentService, long userId, ObjectMapper json, PrintStream diagnostics) {
        this.agentService = Objects.requireNonNull(agentService, "agentService must not be null");
        this.userId = userId;
        this.json = Objects.requireNonNull(json, "json must not be null");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics must not be null");
    }

    /** Answers every input line until EOF. Throws on agent or protocol failure. */
    public void run(BufferedReader in, PrintStream out) throws IOException {
        boolean telemetryNoted = false;
        String line;
        while ((line = in.readLine()) != null) {
            JsonNode request = parse(line);
            String id = requiredText(request, "id");
            String input = requiredText(request, "input");
            if (!telemetryNoted) {
                diagnostics.println("OTLP export is not implemented for the DeepSeek HTTP client; "
                        + "replying with telemetry_export_ok=false.");
                telemetryNoted = true;
            }

            String output = answer(input);

            ObjectNode response = json.createObjectNode();
            response.put("id", id);
            response.put("output", output);
            response.put("telemetry_export_ok", false);
            out.println(json.writeValueAsString(response));
            if (out.checkError()) {
                throw new IOException("Response pipe closed");
            }
        }
    }

    String answer(String input) {
        String text = input.strip();
        String command = text.toLowerCase(Locale.ROOT);
        try {
            if (command.equals("/confirm")) {
                return describe(agentService.confirmRequirements(userId));
            }
            if (command.equals("/cancel")) {
                return describe(agentService.cancelConfirmation(userId));
            }
            if (command.equals("/retry")) {
                return describe(agentService.retryMatch(userId));
            }
            if (command.equals("/buywait") || command.startsWith("/buywait ")) {
                String urgency = text.substring("/buywait".length()).strip();
                return describe(agentService.recommend(userId, urgency));
            }
            if (TextChatCommands.containsCommand(text)) {
                // Text mixed with a command: the command is not run and the state is unchanged.
                return TextChatCommands.invalidInputReply(agentService.current(userId).state());
            }
            return describe(agentService.handleMessage(userId, input));
        } catch (LLMException | RequirementsValidationException | ProductSpecValidationException failure) {
            throw failure;
        } catch (IllegalArgumentException | IllegalStateException rejected) {
            String message = rejected.getMessage();
            return "Error: " + (message == null ? rejected.getClass().getSimpleName() : message);
        }
    }

    private String describe(ChatFlowResponse response) {
        if (response.outOfScope()) {
            String refusal = response.history().get(response.history().size() - 1).content();
            return switch (response.state()) {
                case CONFIRMING -> refusal + "\nReply /confirm to search, or /cancel to start over.";
                case PRESENTING -> refusal
                        + "\nReply /buywait <how urgently you need it> for buy-or-wait advice, or /retry to search again.";
                case GATHERING, SEARCHING -> refusal;
            };
        }
        if (response.match() != null) {
            var match = response.match();
            var listing = match.bestListing();
            return "%s (%s) — %s at %s (%s)%n%s%nReply /buywait <how urgently you need it> for buy-or-wait advice, or /retry to search again."
                    .formatted(match.product().getName(), match.product().getModel(), listing.getPrice(),
                            listing.getRetailer().getName(), listing.getCondition(), match.explanation());
        }
        if (response.noMatchMessage() != null) {
            if (response.constraintsToRelax().isEmpty()) {
                return response.noMatchMessage();
            }
            return response.noMatchMessage() + "\nConsider relaxing: "
                    + String.join(", ", response.constraintsToRelax());
        }
        if (response.state() == ChatState.CONFIRMING && response.requirements() != null) {
            return "Please confirm these requirements:\n" + describe(response.requirements())
                    + "\nReply /confirm to search, or /cancel to start over.";
        }
        if (response.followUpQuestion() != null) {
            return response.followUpQuestion();
        }
        if (!response.history().isEmpty()) {
            return response.history().get(response.history().size() - 1).content();
        }
        return "";
    }

    private String describe(BuyWaitRecommendation recommendation) {
        String text = recommendation.decision() + ": " + recommendation.reason();
        return recommendation.priceHistory() == null ? text + "\nNo price history is available." : text;
    }

    private String describe(Requirements requirements) {
        List<String> lines = new ArrayList<>();
        lines.add("- Category: " + requirements.category());
        if (requirements.maxPrice() != null) {
            lines.add("- Maximum price: " + requirements.maxPrice().toPlainString());
        }
        if (!requirements.mustHaves().isEmpty()) {
            lines.add("- Must have: " + String.join(", ", requirements.mustHaves()));
        }
        if (!requirements.niceToHaves().isEmpty()) {
            lines.add("- Nice to have: " + String.join(", ", requirements.niceToHaves()));
        }
        if (!requirements.excludedBrands().isEmpty()) {
            lines.add("- Excluded brands: " + String.join(", ", requirements.excludedBrands()));
        }
        if (requirements.condition() != null) {
            lines.add("- Condition: " + requirements.condition());
        }
        if (!requirements.attributes().isEmpty()) {
            lines.add("- Specifications: " + requirements.attributes());
        }
        return String.join("\n", lines);
    }

    private JsonNode parse(String line) throws IOException {
        try {
            JsonNode node = json.readTree(line);
            if (node == null || !node.isObject()) {
                throw new IOException("Each input line must be a JSON object");
            }
            return node;
        } catch (JacksonException exception) {
            throw new IOException("Input line is not valid JSON", exception);
        }
    }

    private static String requiredText(JsonNode request, String field) throws IOException {
        JsonNode value = request.get(field);
        if (value == null || !value.isString()) {
            throw new IOException("Input line must contain a string \"" + field + "\" field");
        }
        return value.stringValue();
    }
}
