package com.example.service;

import com.example.platform.security.Caller;
import com.example.platform.security.Role;
import com.example.outbox.EventPublisher;
import com.example.outbox.InMemoryOutboxRepository;
import com.example.repository.InMemoryAccountRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountAccessTest {

    private final Caller ada = new Caller(UUID.randomUUID(), Role.CUSTOMER);
    private final Caller grace = new Caller(UUID.randomUUID(), Role.CUSTOMER);
    private final Caller admin = new Caller(UUID.randomUUID(), Role.ADMIN);

    private AccountService accounts;
    private AccountAccess access;

    @BeforeEach
    void setUp() {
        accounts = new AccountService(new InMemoryAccountRepository(),
                new EventPublisher(new InMemoryOutboxRepository(), InMemoryOutboxRepository.JSON, Clock.systemUTC()),
                Clock.systemUTC(), new SimpleMeterRegistry());
        access = new AccountAccess(accounts);
    }

    @Test
    void ownerCanUseTheirAccount() {
        var account = accounts.openAccount(ada.userId(), "Ada");

        assertThat(access.require(ada, account.id())).isEqualTo(account);
    }

    @Test
    void someoneElsesAccountLooksLikeItDoesNotExist() {
        var account = accounts.openAccount(ada.userId(), "Ada");

        assertThatThrownBy(() -> access.require(grace, account.id()))
                .isInstanceOf(BankingException.AccountNotFound.class);
    }

    @Test
    void adminCanUseAnyAccountIncludingOnesWithNoOwner() {
        var owned = accounts.openAccount(ada.userId(), "Ada");
        var legacy = accounts.openAccount(null, "Before logins");

        assertThat(access.require(admin, owned.id())).isEqualTo(owned);
        assertThat(access.require(admin, legacy.id())).isEqualTo(legacy);
        assertThatThrownBy(() -> access.require(ada, legacy.id()))
                .isInstanceOf(BankingException.AccountNotFound.class);
    }

    @Test
    void customersOnlyListTheirOwnAccounts() {
        var mine = accounts.openAccount(ada.userId(), "Ada");
        var theirs = accounts.openAccount(grace.userId(), "Grace");

        assertThat(access.visibleAccounts(ada)).containsExactly(mine);
        assertThat(access.visibleAccounts(admin)).containsExactlyInAnyOrder(mine, theirs);
    }
}
