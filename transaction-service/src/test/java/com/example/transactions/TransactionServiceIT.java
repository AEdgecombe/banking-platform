package com.example.transactions;

import com.example.platform.security.Caller;
import com.example.platform.security.TestTokens;
import com.example.platform.web.ErrorResponse;
import com.example.transactions.web.TransactionController.TransactionResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** HTTP -> transaction-service -> PostgreSQL. Events are posted the way the outbox does. Needs Docker. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class TransactionServiceIT {

    static final String INTERNAL_TOKEN = "internal-token-for-tests-at-least-32-chars";

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry registry) {
        registry.add("banking.jwt.public-key", TestTokens::publicKeyPem);
        registry.add("banking.internal.token", () -> INTERNAL_TOKEN);
    }

    @Autowired
    TestRestTemplate http;

    private final Caller ada = TestTokens.newCustomer();
    private final UUID account = UUID.randomUUID();

    @Test
    void eventsBecomeHistoryNewestFirst() {
        send(accountOpened(UUID.randomUUID(), account, ada.userId()));
        send(transaction(UUID.randomUUID(), account, ada.userId(), "DEPOSIT", "100.00", "100.00", "2026-01-01T09:00:00Z"));
        // A balance a double can't hold exactly: it would arrive as 12345678901234568.00
        send(transaction(UUID.randomUUID(), account, ada.userId(), "WITHDRAWAL", "30.00", "12345678901234567.89",
                "2026-01-01T10:00:00Z"));

        var history = history(ada, account, TransactionResponse[].class);

        assertThat(history.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(history.getBody()).extracting(TransactionResponse::type).containsExactly("WITHDRAWAL", "DEPOSIT");
        // Exact decimals end to end: never through a double
        assertThat(history.getBody()[1].amount()).isEqualTo(new java.math.BigDecimal("100.00"));
        assertThat(history.getBody()[0].balanceAfter()).isEqualTo(new java.math.BigDecimal("12345678901234567.89"));
    }

    @Test
    void redeliveredEventIsIgnored() {
        var eventId = UUID.randomUUID();
        send(accountOpened(UUID.randomUUID(), account, ada.userId()));
        var deposit = transaction(eventId, account, ada.userId(), "DEPOSIT", "5.00", "5.00", "2026-01-01T09:00:00Z");

        send(deposit);
        send(deposit);

        assertThat(history(ada, account, TransactionResponse[].class).getBody()).hasSize(1);
    }

    @Test
    void internalEndpointNeedsTheServiceToken() {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        var response = http.exchange("/internal/events", HttpMethod.POST,
                new HttpEntity<>(accountOpened(UUID.randomUUID(), account, ada.userId()), headers), ErrorResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void someoneElsesHistoryIs404_butAdminSeesIt() {
        send(accountOpened(UUID.randomUUID(), account, ada.userId()));

        assertThat(history(TestTokens.newCustomer(), account, ErrorResponse.class).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(history(TestTokens.newAdmin(), account, TransactionResponse[].class).getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }

    @Test
    void unknownAccountIs404AndUnknownEventTypeIsAcknowledged() {
        assertThat(history(ada, UUID.randomUUID(), ErrorResponse.class).getBody().code()).isEqualTo("ACCOUNT_NOT_FOUND");

        var future = """
                {"eventId":"%s","type":"SOMETHING_NEW","requestId":null,"occurredAt":"2026-01-01T09:00:00Z","payload":{}}
                """.formatted(UUID.randomUUID());
        assertThat(send(future).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    }

    private ResponseEntity<Void> send(String envelope) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Internal-Token", INTERNAL_TOKEN);
        var response = http.exchange("/internal/events", HttpMethod.POST, new HttpEntity<>(envelope, headers), Void.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        return response;
    }

    private <T> ResponseEntity<T> history(Caller caller, UUID accountId, Class<T> type) {
        var headers = new HttpHeaders();
        headers.setBearerAuth(TestTokens.token(caller));
        return http.exchange("/api/accounts/" + accountId + "/transactions", HttpMethod.GET,
                new HttpEntity<>(headers), type);
    }

    private static String accountOpened(UUID eventId, UUID accountId, UUID ownerId) {
        return """
                {"eventId":"%s","type":"ACCOUNT_OPENED","requestId":"r1","occurredAt":"2026-01-01T08:00:00Z",
                 "payload":{"accountId":"%s","ownerId":"%s","ownerName":"Ada"}}
                """.formatted(eventId, accountId, ownerId);
    }

    private static String transaction(UUID eventId, UUID accountId, UUID ownerId, String type, String amount,
                                      String balanceAfter, String at) {
        return """
                {"eventId":"%s","type":"TRANSACTION_RECORDED","requestId":"r2","occurredAt":"%s",
                 "payload":{"transactionId":"%s","accountId":"%s","ownerId":"%s","type":"%s","amount":%s,
                            "balanceAfter":%s,"transferId":null,"occurredAt":"%s"}}
                """.formatted(eventId, at, UUID.randomUUID(), accountId, ownerId, type, amount, balanceAfter, at);
    }
}
