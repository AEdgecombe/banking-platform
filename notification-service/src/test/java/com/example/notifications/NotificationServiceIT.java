package com.example.notifications;

import com.example.notifications.NotificationStore.Notification;
import com.example.platform.security.Caller;
import com.example.platform.security.TestTokens;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** HTTP -> notification-service -> PostgreSQL. Needs Docker. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class NotificationServiceIT {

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

    @Test
    void ownerSeesOneNotificationPerEventEvenIfRedelivered_andNobodyElseSeesIt() {
        var ada = TestTokens.newCustomer();
        var event = deposit(UUID.randomUUID(), ada.userId());

        send(event);
        send(event);

        assertThat(mine(ada)).singleElement()
                .satisfies(n -> assertThat(n.message()).startsWith("Deposit of 25.00 into account"));
        assertThat(mine(TestTokens.newCustomer())).isEmpty();
    }

    @Test
    void needsTokens() {
        assertThat(http.getForEntity("/api/notifications", String.class).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        assertThat(http.exchange("/internal/events", HttpMethod.POST,
                new HttpEntity<>(deposit(UUID.randomUUID(), UUID.randomUUID()), headers), String.class).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    private void send(String envelope) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Internal-Token", INTERNAL_TOKEN);
        var response = http.exchange("/internal/events", HttpMethod.POST, new HttpEntity<>(envelope, headers), Void.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    }

    private Notification[] mine(Caller caller) {
        var headers = new HttpHeaders();
        headers.setBearerAuth(TestTokens.token(caller));
        return http.exchange("/api/notifications", HttpMethod.GET, new HttpEntity<>(headers), Notification[].class)
                .getBody();
    }

    private static String deposit(UUID eventId, UUID ownerId) {
        return """
                {"eventId":"%s","type":"TRANSACTION_RECORDED","requestId":"r1","occurredAt":"2026-01-01T09:00:00Z",
                 "payload":{"transactionId":"%s","accountId":"%s","ownerId":"%s","type":"DEPOSIT","amount":25.00,
                            "balanceAfter":25.00,"transferId":null,"occurredAt":"2026-01-01T09:00:00Z"}}
                """.formatted(eventId, UUID.randomUUID(), UUID.randomUUID(), ownerId);
    }
}
