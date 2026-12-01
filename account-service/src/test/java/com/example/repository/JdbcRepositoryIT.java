package com.example.repository;

import com.example.model.Account;
import com.example.model.Money;
import com.example.outbox.JdbcOutboxRepository;
import com.example.outbox.OutboxEvent;
import com.example.repository.jdbc.JdbcAccountRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs the real Flyway migrations against a throwaway PostgreSQL. Needs Docker. */
@JdbcTest(properties = {"spring.flyway.schemas=accounts", "spring.flyway.default-schema=accounts"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JdbcAccountRepository.class, JdbcOutboxRepository.class})
@Testcontainers
class JdbcRepositoryIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");

    private static final UUID OWNER = UUID.randomUUID();

    // Postgres stores microseconds, so truncate before comparing round-tripped values
    private final Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);

    @Autowired
    JdbcAccountRepository accounts;

    @Autowired
    JdbcOutboxRepository outbox;

    @Test
    void savesAndReloadsAccount() {
        var account = accounts.save(Account.open(OWNER, "Ada", now));

        assertThat(accounts.findById(account.id())).contains(account);
    }

    @Test
    void saveTwiceUpdatesBalance() {
        var account = accounts.save(Account.open(OWNER, "Ada", now));

        accounts.save(account.withBalance(Money.of("12.34")));

        assertThat(accounts.findByIdForUpdate(account.id()))
                .hasValueSatisfying(a -> assertThat(a.balance()).isEqualTo(Money.of("12.34")));
    }

    @Test
    void databaseRejectsNegativeBalance() {
        var account = accounts.save(Account.open(OWNER, "Ada", now));

        assertThatThrownBy(() -> accounts.save(account.withBalance(Money.of("-0.01"))))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void findsAccountsByOwnerOnly() {
        var mine = accounts.save(Account.open(OWNER, "Ada", now));
        accounts.save(Account.open(UUID.randomUUID(), "Grace", now));

        assertThat(accounts.findByOwnerId(OWNER)).containsExactly(mine);
    }

    @Test
    void outboxClaimsOnlyDueUnsentRowsOldestFirst() {
        var first = outboxEvent(now.minusSeconds(2));
        var second = outboxEvent(now.minusSeconds(1));
        var notYetDue = outboxEvent(now);
        outbox.add(first, now);
        outbox.add(second, now);
        outbox.add(notYetDue, now.plusSeconds(60));

        assertThat(outbox.claimDue(now, 10)).extracting(OutboxEvent::id).containsExactly(first.id(), second.id());

        outbox.markSent(first.id(), now);
        outbox.markFailed(second.id(), "boom", now.plusSeconds(5));

        assertThat(outbox.claimDue(now, 10)).isEmpty();
        assertThat(outbox.claimDue(now.plusSeconds(5), 10)).singleElement()
                .satisfies(e -> assertThat(e.attempts()).isEqualTo(1));
        assertThat(outbox.countPending()).isEqualTo(2);
    }

    private static OutboxEvent outboxEvent(java.time.Instant createdAt) {
        return new OutboxEvent(UUID.randomUUID(), UUID.randomUUID(), "transactions", "TEST",
                "{\"x\":1}", "req-1", createdAt, 0);
    }
}
