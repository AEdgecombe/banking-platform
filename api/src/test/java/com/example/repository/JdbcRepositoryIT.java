package com.example.repository;

import com.example.model.Account;
import com.example.model.Money;
import com.example.platform.security.Role;
import com.example.model.Transaction;
import com.example.model.TransactionType;
import com.example.model.User;
import com.example.repository.jdbc.JdbcAccountRepository;
import com.example.repository.jdbc.JdbcTransactionRepository;
import com.example.repository.jdbc.JdbcUserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs the real Flyway migrations against a throwaway PostgreSQL. Needs Docker. */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JdbcAccountRepository.class, JdbcTransactionRepository.class, JdbcUserRepository.class})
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
    JdbcTransactionRepository transactions;

    @Autowired
    JdbcUserRepository users;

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
    void historyIsNewestFirst() {
        var account = accounts.save(Account.open(OWNER, "Ada", now));
        var older = Transaction.of(account.id(), TransactionType.DEPOSIT, Money.of("5.00"), Money.of("5.00"),
                null, now);
        var newer = Transaction.of(account.id(), TransactionType.WITHDRAWAL, Money.of("2.00"), Money.of("3.00"),
                null, now.plusSeconds(1));
        transactions.save(older);
        transactions.save(newer);

        assertThat(transactions.findByAccountId(account.id())).containsExactly(newer, older);
    }

    @Test
    void findsAccountsByOwnerOnly() {
        var mine = accounts.save(Account.open(OWNER, "Ada", now));
        accounts.save(Account.open(UUID.randomUUID(), "Grace", now));

        assertThat(accounts.findByOwnerId(OWNER)).containsExactly(mine);
    }

    @Test
    void savesAndFindsUser() {
        var user = users.insert(User.create("ada", "hash", Role.CUSTOMER, now));

        assertThat(users.findByUsername("ada")).contains(user);
    }

    @Test
    void duplicateUsernameIsRejected() {
        users.insert(User.create("grace", "hash", Role.CUSTOMER, now));

        assertThatThrownBy(() -> users.insert(User.create("grace", "other", Role.CUSTOMER, now)))
                .isInstanceOf(DuplicateKeyException.class);
    }
}
