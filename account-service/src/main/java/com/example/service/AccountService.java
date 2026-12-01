package com.example.service;

import com.example.model.Account;
import com.example.model.Money;
import com.example.model.TransactionType;
import com.example.outbox.EventPublisher;
import com.example.platform.events.AccountOpened;
import com.example.platform.events.EventTypes;
import com.example.platform.events.TransactionRecorded;
import com.example.repository.AccountRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * Every banking rule lives here. Controllers and the CLI only move data in and out.
 */
@Service
public class AccountService {

    // Versioned because the cached JSON shape changed when ownerId was added in week 5.
    public static final String ACCOUNTS_CACHE = "accounts.v2";

    /** transaction-service keeps account history; it learns about it from these events. */
    static final String TRANSACTIONS = "transactions";
    /** notification-service tells the owner about each change. */
    static final String NOTIFICATIONS = "notifications";

    private final AccountRepository accounts;
    private final EventPublisher events;
    private final Clock clock;

    // Exposed at /actuator/prometheus as transfers_completed_total, etc.
    private final Counter transfersCompleted;
    private final Counter transfersFailed;
    private final Counter overdraftRejections;

    public AccountService(AccountRepository accounts,
                          EventPublisher events,
                          Clock clock,
                          MeterRegistry meters) {
        this.accounts = accounts;
        this.events = events;
        this.clock = clock;
        this.transfersCompleted = Counter.builder("transfers.completed")
                .description("Transfers that moved money").register(meters);
        this.transfersFailed = Counter.builder("transfers.failed")
                .description("Transfers rejected for any reason").register(meters);
        this.overdraftRejections = Counter.builder("overdraft.rejections")
                .description("Withdrawals or transfers rejected for insufficient funds").register(meters);
    }

    @Transactional
    public Account openAccount(UUID ownerId, String ownerName) {
        if (ownerName == null || ownerName.isBlank()) {
            throw new BankingException.InvalidRequest("ownerName", "Owner name is required");
        }
        var account = accounts.save(Account.open(ownerId, ownerName.strip(), clock.instant()));
        events.publish(EventTypes.ACCOUNT_OPENED, new AccountOpened(account.id(), ownerId, account.ownerName()),
                TRANSACTIONS);
        return account;
    }

    @Transactional(readOnly = true)
    @Cacheable(cacheNames = ACCOUNTS_CACHE, key = "#id")
    public Account getAccount(UUID id) {
        return accounts.findById(id).orElseThrow(() -> new BankingException.AccountNotFound(id));
    }

    @Transactional(readOnly = true)
    public List<Account> listAccounts() {
        return accounts.findAll();
    }

    @Transactional(readOnly = true)
    public List<Account> listAccountsOwnedBy(UUID ownerId) {
        return accounts.findByOwnerId(ownerId);
    }

    /** Adds a positive amount to the balance and records a DEPOSIT. */
    @Transactional
    @CacheEvict(cacheNames = ACCOUNTS_CACHE, key = "#accountId")
    public Account deposit(UUID accountId, BigDecimal amount) {
        var money = validAmount(amount);
        var account = lockAccount(accountId);
        var updated = accounts.save(account.withBalance(account.balance().add(money)));
        record(updated, TransactionType.DEPOSIT, money, null);
        return updated;
    }

    /** Takes a positive amount off the balance and records a WITHDRAWAL. Never overdraws. */
    @Transactional
    @CacheEvict(cacheNames = ACCOUNTS_CACHE, key = "#accountId")
    public Account withdraw(UUID accountId, BigDecimal amount) {
        var money = validAmount(amount);
        var account = lockAccount(accountId);
        var updated = accounts.save(account.withBalance(debit(account, money)));
        record(updated, TransactionType.WITHDRAWAL, money, null);
        return updated;
    }

    /**
     * Moves money between two accounts. It either fully happens or not at all: any failure
     * throws a RuntimeException, so @Transactional rolls back whatever was written.
     */
    @Transactional
    @Caching(evict = {
            @CacheEvict(cacheNames = ACCOUNTS_CACHE, key = "#fromId"),
            @CacheEvict(cacheNames = ACCOUNTS_CACHE, key = "#toId")
    })
    public TransferResult transfer(UUID fromId, UUID toId, BigDecimal amount) {
        try {
            var money = validAmount(amount);
            if (fromId == null || toId == null) {
                throw new BankingException.InvalidRequest(fromId == null ? "fromAccountId" : "toAccountId",
                        "Both account IDs are required");
            }
            if (fromId.equals(toId)) {
                throw new BankingException.InvalidRequest("toAccountId", "Cannot transfer to the same account");
            }

            // Always lock the lower UUID first, so A->B and B->A running together cannot deadlock.
            Account from;
            Account to;
            if (fromId.compareTo(toId) < 0) {
                from = lockAccount(fromId);
                to = lockAccount(toId);
            } else {
                to = lockAccount(toId);
                from = lockAccount(fromId);
            }

            var updatedFrom = accounts.save(from.withBalance(debit(from, money)));
            var updatedTo = accounts.save(to.withBalance(to.balance().add(money)));

            var transferId = UUID.randomUUID();
            record(updatedFrom, TransactionType.TRANSFER_OUT, money, transferId);
            record(updatedTo, TransactionType.TRANSFER_IN, money, transferId);

            transfersCompleted.increment();
            return new TransferResult(transferId, updatedFrom, updatedTo);
        } catch (BankingException e) {
            transfersFailed.increment();
            throw e;
        }
    }

    private static BigDecimal validAmount(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0 || amount.stripTrailingZeros().scale() > Money.SCALE) {
            throw new BankingException.InvalidAmount(amount);
        }
        return Money.of(amount);
    }

    private Account lockAccount(UUID id) {
        return accounts.findByIdForUpdate(id).orElseThrow(() -> new BankingException.AccountNotFound(id));
    }

    /** The new balance after taking money out, or InsufficientFunds if it would go below zero. */
    private BigDecimal debit(Account account, BigDecimal money) {
        var newBalance = account.balance().subtract(money);
        if (newBalance.signum() < 0) {
            overdraftRejections.increment();
            throw new BankingException.InsufficientFunds(account.id());
        }
        return newBalance;
    }

    /** History lives in transaction-service; it and notification-service get this through the outbox. */
    private void record(Account account, TransactionType type, BigDecimal money, UUID transferId) {
        events.publish(EventTypes.TRANSACTION_RECORDED, new TransactionRecorded(UUID.randomUUID(), account.id(),
                account.ownerId(), type.name(), money, account.balance(), transferId,
                clock.instant().truncatedTo(ChronoUnit.MICROS)), TRANSACTIONS, NOTIFICATIONS);
    }

    public record TransferResult(UUID transferId, Account from, Account to) {
    }
}
