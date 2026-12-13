package com.eecs3311.productfinder.eval;

import com.eecs3311.productfinder.ProductFinderApplication;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/** Starts the real headless context on H2; no model call is made. */
class EvalSessionLauncherTests {

    private static final String[] H2_ARGS = {
            "--eval-session",
            "--spring.datasource.url=jdbc:h2:mem:eval_launcher;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
            "--spring.datasource.driver-class-name=org.h2.Driver",
            "--spring.datasource.username=sa",
            "--spring.datasource.password=",
            "--product-finder.deepseek.api-key=test-key-not-used"
    };

    @Test
    void writesOnlyProtocolJsonToStdoutAndExitsZeroAtEof() {
        ByteArrayOutputStream stdout = new ByteArrayOutputStream();
        ByteArrayOutputStream stderr = new ByteArrayOutputStream();
        String input = "{\"id\":\"1\",\"input\":\"/confirm\",\"otlp\":{}}\n"
                + "{\"id\":\"2\",\"input\":\"/retry\",\"otlp\":{}}\n";

        int exitCode = EvalSessionLauncher.launch(ProductFinderApplication.class, H2_ARGS,
                new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)),
                new PrintStream(stdout, true, StandardCharsets.UTF_8),
                new PrintStream(stderr, true, StandardCharsets.UTF_8));

        assertThat(exitCode).isZero();
        assertThat(stdout.toString(StandardCharsets.UTF_8).lines().toList()).containsExactly(
                "{\"id\":\"1\",\"output\":\"Error: Expected chat state CONFIRMING but was GATHERING\",\"telemetry_export_ok\":false}",
                "{\"id\":\"2\",\"output\":\"Error: Expected chat state PRESENTING but was GATHERING\",\"telemetry_export_ok\":false}");
        assertThat(stderr.toString(StandardCharsets.UTF_8)).contains("Eval session ready");
    }

    @Test
    void exitsNonzeroOnMalformedInput() {
        ByteArrayOutputStream stdout = new ByteArrayOutputStream();

        int exitCode = EvalSessionLauncher.launch(ProductFinderApplication.class, H2_ARGS,
                new ByteArrayInputStream("not json\n".getBytes(StandardCharsets.UTF_8)),
                new PrintStream(stdout, true, StandardCharsets.UTF_8),
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));

        assertThat(exitCode).isEqualTo(1);
        assertThat(stdout.size()).isZero();
    }
}
