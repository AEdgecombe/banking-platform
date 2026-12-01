package com.example;

import com.example.platform.security.TestTokens;
import com.example.platform.web.ErrorResponse;
import com.example.web.ApiModels.AccountResponse;
import com.example.web.ApiModels.TransferResponse;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Full stack: HTTP -> security -> service -> PostgreSQL, with Redis caching. Needs Docker.
 * Tokens are minted by TestTokens, shaped exactly like user-service's.
 * Spring Boot turns metrics export off in tests by default, which would hide
 * /actuator/prometheus, so this test switches it back on.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureObservability(tracing = false)
class AccountServiceIT {

    // Started once per JVM and never stopped by JUnit (Testcontainers removes them after exit).
    // The outbox relay keeps polling until Spring closes its cached context at JVM exit, so the
    // database must outlive the test class or shutdown hangs waiting for a connection.
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");

    @ServiceConnection(name = "redis")
    static final GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    static {
        postgres.start();
        redis.start();
    }

    static final String INTERNAL_TOKEN = "internal-token-for-tests-at-least-32-chars";

    /** Stands in for transaction-service: records every event the outbox delivers. */
    static final StubReceiver transactionService = StubReceiver.start();
    static final StubReceiver notificationService = StubReceiver.start();

    @AfterAll
    static void stopStub() {
        transactionService.stop();
        notificationService.stop();
    }

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry registry) {
        registry.add("banking.jwt.public-key", TestTokens::publicKeyPem);
        registry.add("banking.internal.token", () -> INTERNAL_TOKEN);
        registry.add("banking.outbox.destinations.transactions", transactionService::url);
        registry.add("banking.outbox.destinations.notifications", notificationService::url);
        registry.add("banking.outbox.poll-interval", () -> "100ms");
    }

    @Autowired
    TestRestTemplate http;

    @Test
    void openThenFetchAccount_twiceSoTheSecondReadComesFromRedis() {
        var ada = newCustomer();
        var created = call(ada, HttpMethod.POST, "/api/accounts", Map.of("ownerName", "Ada"), AccountResponse.class);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        var id = created.getBody().id();

        var first = call(ada, HttpMethod.GET, "/api/accounts/" + id, null, AccountResponse.class).getBody();
        var second = call(ada, HttpMethod.GET, "/api/accounts/" + id, null, AccountResponse.class).getBody();

        assertThat(first).isEqualTo(created.getBody());
        assertThat(second).isEqualTo(first);
    }

    @Test
    void noTokenOrTamperedToken_is401() {
        assertThat(http.getForEntity("/api/accounts", ErrorResponse.class).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);

        var tampered = newCustomer() + "x";
        var response = call(tampered, HttpMethod.GET, "/api/accounts", null, ErrorResponse.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody().code()).isEqualTo("UNAUTHORIZED");
    }

    @Test
    void customerCannotSeeSomeoneElsesAccount_butAdminCan() {
        var ada = newCustomer();
        var grace = newCustomer();
        var adasAccount = open(ada, "Ada");

        assertThat(call(grace, HttpMethod.GET, "/api/accounts/" + adasAccount, null, ErrorResponse.class)
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(call(grace, HttpMethod.GET, "/api/accounts", null, AccountResponse[].class).getBody()).isEmpty();

        var admin = TestTokens.token(TestTokens.newAdmin());
        assertThat(call(admin, HttpMethod.GET, "/api/accounts/" + adasAccount, null, AccountResponse.class)
                .getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void depositThenRead_evictsCachedBalance() {
        var ada = newCustomer();
        var id = open(ada, "Ada");
        balance(ada, id); // warm the cache

        deposit(ada, id, "25.50");

        assertThat(balance(ada, id)).isEqualByComparingTo("25.50");
    }

    @Test
    void transferToAnotherCustomer_movesMoneyButHidesTheirAccount() {
        var ada = newCustomer();
        var grace = newCustomer();
        var from = open(ada, "Ada");
        var to = open(grace, "Grace");
        deposit(ada, from, "100.00");

        var result = call(ada, HttpMethod.POST, "/api/transfers",
                Map.of("fromAccountId", from, "toAccountId", to, "amount", "40.00"), TransferResponse.class).getBody();

        assertThat(result.from().balance()).isEqualByComparingTo("60.00");
        assertThat(result.to()).isNull();
        assertThat(balance(grace, to)).isEqualByComparingTo("40.00");
    }

    @Test
    void outboxDeliversHistoryToTransactionServiceWithTokenAndRequestId() {
        var ada = newCustomer();
        var from = open(ada, "Ada");
        var to = open(ada, "Ada savings");
        deposit(ada, from, "100.00");
        var headers = new HttpHeaders();
        headers.setBearerAuth(ada);
        headers.set("X-Request-Id", "trace-me-123");

        var result = http.exchange("/api/transfers", HttpMethod.POST, new HttpEntity<>(
                Map.of("fromAccountId", from, "toAccountId", to, "amount", "40.00"), headers), TransferResponse.class)
                .getBody();

        var received = transactionService.awaitEvents(e -> e.body().contains(result.transferId().toString()), 2);
        assertThat(received).allSatisfy(e -> {
            assertThat(e.internalToken()).isEqualTo(INTERNAL_TOKEN);
            assertThat(e.requestId()).isEqualTo("trace-me-123");
            assertThat(e.body()).contains("\"type\":\"TRANSACTION_RECORDED\"");
        });
        assertThat(received).anySatisfy(e -> assertThat(e.body()).contains("TRANSFER_OUT"));
        assertThat(received).anySatisfy(e -> assertThat(e.body()).contains("TRANSFER_IN"));
        assertThat(notificationService.awaitEvents(e -> e.body().contains(result.transferId().toString()), 2))
                .hasSize(2);
    }

    @Test
    void outboxRetriesWhenTransactionServiceIsDown() {
        var ada = newCustomer();
        transactionService.failNext(1);

        var account = open(ada, "Ada");

        var received = transactionService.awaitEvents(e -> e.body().contains(account.toString())
                && e.body().contains("ACCOUNT_OPENED"), 1);
        assertThat(received).hasSize(1);
    }

    @Test
    void cannotTransferOutOfSomeoneElsesAccount() {
        var ada = newCustomer();
        var grace = newCustomer();
        var adas = open(ada, "Ada");
        var graces = open(grace, "Grace");
        deposit(ada, adas, "10.00");

        var response = call(grace, HttpMethod.POST, "/api/transfers",
                Map.of("fromAccountId", adas, "toAccountId", graces, "amount", "5.00"), ErrorResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(balance(ada, adas)).isEqualByComparingTo("10.00");
    }

    @Test
    void overdraftIsRejectedWith422AndChangesNothing() {
        var ada = newCustomer();
        var from = open(ada, "Ada");
        var to = open(ada, "Ada savings");
        deposit(ada, from, "10.00");

        var response = call(ada, HttpMethod.POST, "/api/transfers",
                Map.of("fromAccountId", from, "toAccountId", to, "amount", "10.01"), ErrorResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getBody().code()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(balance(ada, from)).isEqualByComparingTo("10.00");
        assertThat(balance(ada, to)).isEqualByComparingTo("0.00");
    }

    /** Opposite transfers at the same time would deadlock without a fixed lock order. */
    @Test
    void concurrentOppositeTransfers_allSucceedAndConserveMoney() throws Exception {
        var ada = newCustomer();
        var a = open(ada, "A");
        var b = open(ada, "B");
        deposit(ada, a, "1000.00");
        deposit(ada, b, "1000.00");

        var pool = Executors.newFixedThreadPool(8);
        try {
            var futures = new ArrayList<Future<HttpStatus>>();
            for (int i = 0; i < 40; i++) {
                var from = i % 2 == 0 ? a : b;
                var to = i % 2 == 0 ? b : a;
                Callable<HttpStatus> transfer = () -> HttpStatus.valueOf(call(ada, HttpMethod.POST, "/api/transfers",
                        Map.of("fromAccountId", from, "toAccountId", to, "amount", "1.00"), String.class)
                        .getStatusCode().value());
                futures.add(pool.submit(transfer));
            }
            for (var f : futures) {
                assertThat(f.get(30, TimeUnit.SECONDS)).isEqualTo(HttpStatus.OK);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(balance(ada, a)).isEqualByComparingTo("1000.00");
        assertThat(balance(ada, b)).isEqualByComparingTo("1000.00");
    }

    @Test
    void prometheusEndpointExposesBusinessCounters() {
        var body = http.getForObject("/actuator/prometheus", String.class);

        assertThat(body)
                .contains("transfers_completed_total")
                .contains("transfers_failed_total")
                .contains("overdraft_rejections_total")
                .contains("outbox_pending")
                .contains("outbox_delivered_total");
    }

    @Test
    void openApiSpecIsPublished() {
        var response = http.getForEntity("/v3/api-docs", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("/api/transfers");
    }

    /** A token for a brand-new customer, signed like user-service would. */
    private String newCustomer() {
        return TestTokens.token(TestTokens.newCustomer());
    }

    private <T> ResponseEntity<T> call(String token, HttpMethod method, String path, Object body, Class<T> type) {
        var headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return http.exchange(path, method, new HttpEntity<>(body, headers), type);
    }

    private UUID open(String token, String ownerName) {
        return call(token, HttpMethod.POST, "/api/accounts", Map.of("ownerName", ownerName), AccountResponse.class)
                .getBody().id();
    }

    private void deposit(String token, UUID id, String amount) {
        var response = call(token, HttpMethod.POST, "/api/accounts/" + id + "/deposits",
                Map.of("amount", amount), AccountResponse.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    private BigDecimal balance(String token, UUID id) {
        return call(token, HttpMethod.GET, "/api/accounts/" + id, null, AccountResponse.class).getBody().balance();
    }
}
