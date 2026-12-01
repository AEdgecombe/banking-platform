package com.example.service;

import com.example.model.Account;
import com.example.model.Money;
import com.example.outbox.EventPublisher;
import com.example.outbox.InMemoryOutboxRepository;
import com.example.platform.events.EventTypes;
import com.example.platform.events.TransactionRecorded;
import com.example.repository.InMemoryAccountRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountServiceTest {

    private static final UUID OWNER = UUID.randomUUID();

    private final Clock clock = Clock.fixed(Instant.parse("2026-01-01T09:00:00Z"), ZoneOffset.UTC);

    private InMemoryAccountRepository accounts;
    private InMemoryOutboxRepository outbox;
    private SimpleMeterRegistry meters;
    private AccountService service;

    @BeforeEach
    void setUp() {
        accounts = new InMemoryAccountRepository();
        outbox = new InMemoryOutboxRepository();
        meters = new SimpleMeterRegistry();
        service = new AccountService(accounts, new EventPublisher(outbox, InMemoryOutboxRepository.JSON, clock),
                clock, meters);
    }

    @Test
    void openAccount_startsAtZero() {
        Account account = service.openAccount(OWNER, "  Ada Lovelace ");

        assertThat(account.ownerName()).isEqualTo("Ada Lovelace");
        assertThat(account.ownerId()).isEqualTo(OWNER);
        assertThat(account.balance()).isEqualTo(Money.ZERO);
        assertThat(account.createdAt()).isEqualTo(clock.instant());
        assertThat(accounts.findById(account.id())).contains(account);
    }

    @Test
    void openAccount_tellsTransactionServiceWhoOwnsIt() {
        var account = service.openAccount(OWNER, "Ada");

        assertThat(outbox.events()).singleElement().satisfies(e -> {
            assertThat(e.type()).isEqualTo(EventTypes.ACCOUNT_OPENED);
            assertThat(e.destination()).isEqualTo("transactions");
            assertThat(e.payload()).contains(account.id().toString()).contains(OWNER.toString());
        });
    }

    @Test
    void openAccount_rejectsBlankOwner() {
        assertThatThrownBy(() -> service.openAccount(OWNER, " "))
                .isInstanceOf(BankingException.InvalidRequest.class);
    }

    @Test
    void getAccount_unknownId_throwsNotFound() {
        assertThatThrownBy(() -> service.getAccount(UUID.randomUUID()))
                .isInstanceOf(BankingException.AccountNotFound.class);
    }

    /** The Week 2 rules: deposit, withdraw and transfer. */
    @Nested
    class MoneyMovement {

        @Test
        void deposit_isPublishedToHistoryAndNotificationsWithOneEventId() {
            var account = service.openAccount(OWNER, "Ada");

            service.deposit(account.id(), Money.of("10.00"));

            var deliveries = outbox.events().stream()
                    .filter(e -> e.type().equals(EventTypes.TRANSACTION_RECORDED)).toList();
            assertThat(deliveries).extracting(e -> e.destination())
                    .containsExactlyInAnyOrder("transactions", "notifications");
            assertThat(deliveries).extracting(e -> e.eventId()).containsOnly(deliveries.get(0).eventId());
        }

        @Test
        void deposit_increasesBalanceAndRecordsTransaction() {
            var account = service.openAccount(OWNER, "Ada");

            var updated = service.deposit(account.id(), Money.of("100.00"));

            assertThat(updated.balance()).isEqualTo(Money.of("100.00"));
            assertThat(outbox.recorded(account.id()))
                    .singleElement()
                    .satisfies(tx -> {
                        assertThat(tx.type()).isEqualTo("DEPOSIT");
                        assertThat(tx.balanceAfter()).isEqualTo(Money.of("100.00"));
                    });
        }

        @ParameterizedTest
        @ValueSource(strings = {"0", "-1.00", "0.001"})
        void deposit_rejectsInvalidAmounts(String amount) {
            var account = service.openAccount(OWNER, "Ada");

            assertThatThrownBy(() -> service.deposit(account.id(), new BigDecimal(amount)))
                    .isInstanceOf(BankingException.InvalidAmount.class);
            assertThat(service.getAccount(account.id()).balance()).isEqualTo(Money.ZERO);
        }

        @Test
        void withdraw_cannotOverdraw() {
            var account = service.openAccount(OWNER, "Ada");
            service.deposit(account.id(), Money.of("50.00"));

            assertThatThrownBy(() -> service.withdraw(account.id(), Money.of("50.01")))
                    .isInstanceOf(BankingException.InsufficientFunds.class);

            assertThat(service.getAccount(account.id()).balance()).isEqualTo(Money.of("50.00"));
            assertThat(meters.counter("overdraft.rejections").count()).isEqualTo(1.0);
        }

        @Test
        void withdraw_exactBalanceLeavesZero() {
            var account = service.openAccount(OWNER, "Ada");
            service.deposit(account.id(), Money.of("50.00"));

            assertThat(service.withdraw(account.id(), Money.of("50.00")).balance()).isEqualTo(Money.ZERO);
        }

        @Test
        void transfer_movesMoneyAndLinksBothSides() {
            var from = service.openAccount(OWNER, "Ada");
            var to = service.openAccount(OWNER, "Grace");
            service.deposit(from.id(), Money.of("100.00"));

            var result = service.transfer(from.id(), to.id(), Money.of("30.00"));

            assertThat(result.from().balance()).isEqualTo(Money.of("70.00"));
            assertThat(result.to().balance()).isEqualTo(Money.of("30.00"));
            assertThat(outbox.recorded(from.id()))
                    .filteredOn(tx -> tx.type().equals("TRANSFER_OUT"))
                    .singleElement()
                    .extracting(TransactionRecorded::transferId)
                    .isEqualTo(result.transferId());
            assertThat(outbox.recorded(to.id()))
                    .filteredOn(tx -> tx.type().equals("TRANSFER_IN"))
                    .singleElement()
                    .extracting(TransactionRecorded::transferId)
                    .isEqualTo(result.transferId());
            assertThat(meters.counter("transfers.completed").count()).isEqualTo(1.0);
        }

        @Test
        void transfer_insufficientFunds_changesNothing() {
            var from = service.openAccount(OWNER, "Ada");
            var to = service.openAccount(OWNER, "Grace");
            service.deposit(from.id(), Money.of("10.00"));

            assertThatThrownBy(() -> service.transfer(from.id(), to.id(), Money.of("10.01")))
                    .isInstanceOf(BankingException.InsufficientFunds.class);

            assertThat(service.getAccount(from.id()).balance()).isEqualTo(Money.of("10.00"));
            assertThat(service.getAccount(to.id()).balance()).isEqualTo(Money.ZERO);
            assertThat(outbox.recorded(to.id())).isEmpty();
            assertThat(meters.counter("transfers.failed").count()).isEqualTo(1.0);
        }

        @Test
        void transfer_toSameAccount_isRejected() {
            var account = service.openAccount(OWNER, "Ada");
            service.deposit(account.id(), Money.of("10.00"));

            assertThatThrownBy(() -> service.transfer(account.id(), account.id(), Money.of("1.00")))
                    .isInstanceOf(BankingException.InvalidRequest.class);
        }

        @Test
        void transfer_unknownTarget_changesNothing() {
            var from = service.openAccount(OWNER, "Ada");
            service.deposit(from.id(), Money.of("10.00"));

            assertThatThrownBy(() -> service.transfer(from.id(), UUID.randomUUID(), Money.of("1.00")))
                    .isInstanceOf(BankingException.AccountNotFound.class);
            assertThat(service.getAccount(from.id()).balance()).isEqualTo(Money.of("10.00"));
        }

        @Test
        void deposit_unknownAccount_throwsNotFound() {
            assertThatThrownBy(() -> service.deposit(UUID.randomUUID(), Money.of("1.00")))
                    .isInstanceOf(BankingException.AccountNotFound.class);
        }

        @Test
        void deposit_nullAmount_isRejected() {
            var account = service.openAccount(OWNER, "Ada");

            assertThatThrownBy(() -> service.deposit(account.id(), null))
                    .isInstanceOf(BankingException.InvalidAmount.class);
        }

        @Test
        void deposit_acceptsTrailingZerosBeyondTwoPlaces() {
            var account = service.openAccount(OWNER, "Ada");

            assertThat(service.deposit(account.id(), new BigDecimal("1.500")).balance())
                    .isEqualTo(Money.of("1.50"));
        }

        @ParameterizedTest
        @ValueSource(strings = {"0", "-1.00", "0.001"})
        void withdraw_rejectsInvalidAmounts(String amount) {
            var account = service.openAccount(OWNER, "Ada");
            service.deposit(account.id(), Money.of("10.00"));

            assertThatThrownBy(() -> service.withdraw(account.id(), new BigDecimal(amount)))
                    .isInstanceOf(BankingException.InvalidAmount.class);
            assertThat(outbox.recorded(account.id())).hasSize(1);
        }

        @Test
        void withdraw_recordsTransactionWithBalanceAfter() {
            var account = service.openAccount(OWNER, "Ada");
            service.deposit(account.id(), Money.of("50.00"));

            service.withdraw(account.id(), Money.of("20.00"));

            assertThat(outbox.recorded(account.id()))
                    .filteredOn(tx -> tx.type().equals("WITHDRAWAL"))
                    .singleElement()
                    .satisfies(tx -> {
                        assertThat(tx.amount()).isEqualTo(Money.of("20.00"));
                        assertThat(tx.balanceAfter()).isEqualTo(Money.of("30.00"));
                    });
        }

        @Test
        void transfer_insufficientFunds_countsAsOverdraftRejection() {
            var from = service.openAccount(OWNER, "Ada");
            var to = service.openAccount(OWNER, "Grace");

            assertThatThrownBy(() -> service.transfer(from.id(), to.id(), Money.of("0.01")))
                    .isInstanceOf(BankingException.InsufficientFunds.class);

            assertThat(meters.counter("overdraft.rejections").count()).isEqualTo(1.0);
            assertThat(meters.counter("transfers.completed").count()).isZero();
        }

        @Test
        void transfer_invalidAmount_countsAsFailed() {
            var from = service.openAccount(OWNER, "Ada");
            var to = service.openAccount(OWNER, "Grace");

            assertThatThrownBy(() -> service.transfer(from.id(), to.id(), Money.of("-5.00")))
                    .isInstanceOf(BankingException.InvalidAmount.class);
            assertThat(meters.counter("transfers.failed").count()).isEqualTo(1.0);
        }

        @Test
        void transfer_worksInBothLockOrders() {
            var a = service.openAccount(OWNER, "Ada");
            var b = service.openAccount(OWNER, "Grace");
            service.deposit(a.id(), Money.of("10.00"));
            service.deposit(b.id(), Money.of("10.00"));

            service.transfer(a.id(), b.id(), Money.of("3.00"));
            service.transfer(b.id(), a.id(), Money.of("1.00"));

            assertThat(service.getAccount(a.id()).balance()).isEqualTo(Money.of("8.00"));
            assertThat(service.getAccount(b.id()).balance()).isEqualTo(Money.of("12.00"));
        }
    }
}
