package com.eecs3311.productfinder.eval;

import com.eecs3311.productfinder.application.AgentService;
import com.eecs3311.productfinder.application.auth.AuthService;
import com.eecs3311.productfinder.infrastructure.llm.DeepSeekProperties;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;

/**
 * Starts the application headless for {@code java -jar my-agent.jar --eval-session}.
 *
 * <p>The agent, its eval user and its conversation are created once, before the input loop.
 * While the session runs, {@code System.out} points at stderr, so Spring and library logging
 * cannot corrupt the JSON-line protocol on the real stdout.
 */
public final class EvalSessionLauncher {

    public static final String FLAG = "--eval-session";

    private EvalSessionLauncher() {
    }

    public static boolean isRequested(String[] args) {
        return Arrays.asList(args).contains(FLAG);
    }

    /** Returns the process exit code: 0 at EOF, 1 on startup, agent or protocol failure. */
    public static int launch(Class<?> source, String[] args, InputStream stdin,
                             PrintStream protocolOut, PrintStream diagnostics) {
        PrintStream previousOut = System.out;
        System.setOut(diagnostics);
        try {
            SpringApplication application = new SpringApplication(source);
            application.setWebApplicationType(WebApplicationType.NONE);
            application.setBannerMode(Banner.Mode.OFF);
            String[] springArgs = Arrays.stream(args).filter(arg -> !arg.equals(FLAG)).toArray(String[]::new);

            try (ConfigurableApplicationContext context = application.run(springArgs)) {
                DeepSeekProperties model = context.getBean(DeepSeekProperties.class);
                if (model.apiKey() == null || model.apiKey().isBlank()) {
                    diagnostics.println("Evaluation failed: DEEPSEEK_API_KEY is not set.");
                    return 1;
                }
                long userId = createEvalUser(context.getBean(AuthService.class));
                EvalSession session = new EvalSession(
                        context.getBean(AgentService.class), userId, JsonMapper.builder().build(), diagnostics);
                diagnostics.println("Eval session ready (model " + model.model() + "); reading inputs from stdin.");
                session.run(new BufferedReader(new InputStreamReader(stdin, StandardCharsets.UTF_8)), protocolOut);
                return 0;
            }
        } catch (Exception failure) {
            diagnostics.println("Evaluation failed: " + failure);
            failure.printStackTrace(diagnostics);
            return 1;
        } finally {
            diagnostics.flush();
            System.setOut(previousOut);
        }
    }

    /** A fresh user per session: default profile, empty saved list, empty conversation. */
    private static long createEvalUser(AuthService authService) {
        String username = "kuma-eval-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        byte[] secret = new byte[24];
        new SecureRandom().nextBytes(secret);
        String password = Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
        return authService.register(username, password).getId();
    }
}
