package com.example.cli;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Uses the JDK's built-in HTTP server as a stub API, so no running backend is needed. */
class ApiClientTest {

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
    void parsesAccount() {
        var id = UUID.randomUUID();
        stub("/api/accounts/" + id, 200, """
                {"id":"%s","ownerName":"Ada","balance":12.50,"createdAt":"2026-01-01T09:00:00Z"}
                """.formatted(id));

        var account = client.getAccount(id);

        assertThat(account.ownerName()).isEqualTo("Ada");
        assertThat(account.balance()).isEqualByComparingTo(new BigDecimal("12.50"));
    }

    @Test
    void turnsErrorBodyIntoApiException() {
        var id = UUID.randomUUID();
        stub("/api/accounts/" + id + "/withdrawals", 422, """
                {"code":"INSUFFICIENT_FUNDS","message":"Account has insufficient funds","field":"amount"}
                """);

        assertThatThrownBy(() -> client.withdraw(id, new BigDecimal("10.00")))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.status()).isEqualTo(422);
                    assertThat(e.code()).isEqualTo("INSUFFICIENT_FUNDS");
                    assertThat(e.field()).isEqualTo("amount");
                });
    }

    @Test
    void unreachableApiIsReportedNotThrownRaw() {
        server.stop(0);

        assertThatThrownBy(() -> client.listAccounts())
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo("UNREACHABLE"));
    }

    @Test
    void loginKeepsTokenAndSendsItAsBearer() {
        stub("/api/auth/login", 200, """
                {"token":"abc.def.ghi","expiresAt":"2026-01-01T09:15:00Z",
                 "user":{"id":"%s","username":"ada","role":"CUSTOMER"}}
                """.formatted(UUID.randomUUID()));
        var seenAuth = new AtomicReference<String>();
        server.createContext("/api/accounts", exchange -> {
            seenAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            var bytes = "[]".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (var os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });

        var user = client.login("ada", "correct horse");
        client.listAccounts();

        assertThat(user.username()).isEqualTo("ada");
        assertThat(seenAuth.get()).isEqualTo("Bearer abc.def.ghi");
    }

    @Test
    void unauthorisedResponseForgetsToken() {
        stub("/api/auth/login", 200, """
                {"token":"expired","expiresAt":"2026-01-01T09:15:00Z",
                 "user":{"id":"%s","username":"ada","role":"CUSTOMER"}}
                """.formatted(UUID.randomUUID()));
        stub("/api/accounts", 401, """
                {"code":"UNAUTHORIZED","message":"Log in first","field":null}
                """);
        client.login("ada", "correct horse");

        assertThatThrownBy(() -> client.listAccounts()).isInstanceOf(ApiException.class);
        assertThat(client.isLoggedIn()).isFalse();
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
