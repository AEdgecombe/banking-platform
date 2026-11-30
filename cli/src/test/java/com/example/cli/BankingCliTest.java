package com.example.cli;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Drives the menus with scripted input against a stub API. */
class BankingCliTest {

    private HttpServer server;
    private ApiClient client;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.start();
        client = new ApiClient(URI.create("http://localhost:" + server.getAddress().getPort()));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void loginThenListAccountsThenQuit() {
        var accountId = UUID.randomUUID();
        stub("/api/auth/login", 200, """
                {"token":"t","expiresAt":"2026-01-01T09:15:00Z",
                 "user":{"id":"%s","username":"ada","role":"CUSTOMER"}}
                """.formatted(UUID.randomUUID()));
        stub("/api/accounts", 200, """
                [{"id":"%s","ownerName":"Ada","balance":12.50,"createdAt":"2026-01-01T09:00:00Z"}]
                """.formatted(accountId));

        var output = run("1\nada\ncorrect horse\n2\n0\n");

        assertThat(output).contains("Logged in as ada (CUSTOMER)").contains(accountId.toString()).contains("12.5");
    }

    @Test
    void failedLoginShowsTheErrorAndStaysOnLoginMenu() {
        stub("/api/auth/login", 401, """
                {"code":"INVALID_CREDENTIALS","message":"Username or password is wrong","field":null}
                """);

        var output = run("1\nada\nwrong\n0\n");

        assertThat(output).contains("Error [INVALID_CREDENTIALS]").doesNotContain("Open account");
    }

    private String run(String input) {
        var out = new ByteArrayOutputStream();
        var in = new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8));
        new BankingCli(client, in, new PrintStream(out, true, StandardCharsets.UTF_8), null).run();
        return out.toString(StandardCharsets.UTF_8);
    }

    private void stub(String path, int status, String body) {
        server.createContext(path, exchange -> {
            var bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (var os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
    }
}
