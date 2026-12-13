package com.eecs3311.productfinder;

import com.eecs3311.productfinder.eval.EvalSessionLauncher;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.WebApplicationType;

import java.io.BufferedOutputStream;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

@SpringBootApplication
public class ProductFinderApplication {

    public static void main(String[] args) {
        if (EvalSessionLauncher.isRequested(args)) {
            PrintStream protocolOut = new PrintStream(
                    new BufferedOutputStream(new FileOutputStream(FileDescriptor.out)), true, StandardCharsets.UTF_8);
            System.exit(EvalSessionLauncher.launch(
                    ProductFinderApplication.class, args, System.in, protocolOut, System.err));
        }
        SpringApplication application = new SpringApplication(ProductFinderApplication.class);
        boolean cliEnabled = Boolean.getBoolean("app.cli.enabled")
                || java.util.Arrays.stream(args).anyMatch(argument ->
                        argument.equals("--app.cli.enabled") || argument.equals("--app.cli.enabled=true"));
        if (cliEnabled) {
            application.setWebApplicationType(WebApplicationType.NONE);
        }
        application.run(args);
    }
}
