package com.example;

import com.example.web.ApiModels.AccountResponse;
import com.example.web.ApiModels.ErrorResponse;
import com.example.web.ApiModels.TransactionResponse;
import com.example.web.ApiModels.TransferResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpStatus;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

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
 * Full stack: HTTP -> service -> PostgreSQL, with Redis caching. Needs Docker.
 * Spring Boot turns metrics export off in tests by default, which would hide
 * /actuator/prometheus, so this test switches it back on.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureObservability(tracing = false)
@Testcontainers
class BankingApplicationIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");

    @Container
    @ServiceConnection(name = "redis")
    static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @Autowired
    TestRestTemplate http;

    @Test
    void openThenFetchAccount_twiceSoTheSecondReadComesFromRedis() {
        var created = http.postForEntity("/api/accounts", Map.of("ownerName", "Ada"), AccountResponse.class);
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        var id = created.getBody().id();

        var first = http.getForObject("/api/accounts/{id}", AccountResponse.class, id);
        var second = http.getForObject("/api/accounts/{id}", AccountResponse.class, id);

        assertThat(first).isEqualTo(created.getBody());
        assertThat(second).isEqualTo(first);
    }

    @Test
    void prometheusEndpointExposesBusinessCounters() {
        var body = http.getForObject("/actuator/prometheus", String.class);

        assertThat(body)
                .contains("transfers_completed_total")
                .contains("transfers_failed_total")
                .contains("overdraft_rejections_total");
    }

    @Test
    void openApiSpecIsPublished() {
        var response = http.getForEntity("/v3/api-docs", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("/api/transfers");
    }

    @Test
    void depositThenRead_evictsCachedBalance() {
        var id = open("Ada");
        http.getForObject("/api/accounts/{id}", AccountResponse.class, id); // warm the cache

        var deposited = http.postForEntity("/api/accounts/{id}/deposits", Map.of("amount", "25.50"),
                AccountResponse.class, id);

        assertThat(deposited.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(balance(id)).isEqualByComparingTo("25.50");
    }

    @Test
    void transferMovesMoneyAndShowsInBothHistories() {
        var from = open("Ada");
        var to = open("Grace");
        deposit(from, "100.00");

        var result = http.postForObject("/api/transfers",
                Map.of("fromAccountId", from, "toAccountId", to, "amount", "40.00"), TransferResponse.class);

        assertThat(balance(from)).isEqualByComparingTo("60.00");
        assertThat(balance(to)).isEqualByComparingTo("40.00");
        var toHistory = http.getForObject("/api/accounts/{id}/transactions", TransactionResponse[].class, to);
        assertThat(toHistory).singleElement()
                .satisfies(tx -> assertThat(tx.transferId()).isEqualTo(result.transferId()));
    }

    @Test
    void overdraftIsRejectedWith422AndChangesNothing() {
        var from = open("Ada");
        var to = open("Grace");
        deposit(from, "10.00");

        var response = http.postForEntity("/api/transfers",
                Map.of("fromAccountId", from, "toAccountId", to, "amount", "10.01"), ErrorResponse.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getBody().code()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(balance(from)).isEqualByComparingTo("10.00");
        assertThat(balance(to)).isEqualByComparingTo("0.00");
    }

    /** Opposite transfers at the same time would deadlock without a fixed lock order. */
    @Test
    void concurrentOppositeTransfers_allSucceedAndConserveMoney() throws Exception {
        var a = open("Ada");
        var b = open("Grace");
        deposit(a, "1000.00");
        deposit(b, "1000.00");

        var pool = Executors.newFixedThreadPool(8);
        try {
            var futures = new ArrayList<Future<HttpStatus>>();
            for (int i = 0; i < 40; i++) {
                var from = i % 2 == 0 ? a : b;
                var to = i % 2 == 0 ? b : a;
                Callable<HttpStatus> call = () -> HttpStatus.valueOf(http.postForEntity("/api/transfers",
                        Map.of("fromAccountId", from, "toAccountId", to, "amount", "1.00"), String.class)
                        .getStatusCode().value());
                futures.add(pool.submit(call));
            }
            for (var f : futures) {
                assertThat(f.get(30, TimeUnit.SECONDS)).isEqualTo(HttpStatus.OK);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(balance(a)).isEqualByComparingTo("1000.00");
        assertThat(balance(b)).isEqualByComparingTo("1000.00");
    }

    private UUID open(String owner) {
        return http.postForObject("/api/accounts", Map.of("ownerName", owner), AccountResponse.class).id();
    }

    private void deposit(UUID id, String amount) {
        var response = http.postForEntity("/api/accounts/{id}/deposits", Map.of("amount", amount),
                AccountResponse.class, id);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    private BigDecimal balance(UUID id) {
        return http.getForObject("/api/accounts/{id}", AccountResponse.class, id).balance();
    }
}
