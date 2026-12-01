package com.example.transactions.repository;

import com.example.transactions.model.Transaction;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** All three tables of the transactions schema. */
@Repository
public class TransactionStore {

    private static final RowMapper<Transaction> ROW_MAPPER = (rs, rowNum) -> new Transaction(
            rs.getObject("id", UUID.class),
            rs.getObject("account_id", UUID.class),
            rs.getObject("owner_id", UUID.class),
            rs.getString("type"),
            rs.getBigDecimal("amount"),
            rs.getBigDecimal("balance_after"),
            rs.getObject("transfer_id", UUID.class),
            rs.getObject("created_at", OffsetDateTime.class).toInstant());

    private final JdbcClient jdbc;

    public TransactionStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** false if this event was handled before. */
    public boolean markProcessed(UUID eventId, Instant now) {
        return jdbc.sql("""
                        INSERT INTO transactions.processed_event (event_id, processed_at) VALUES (:id, :now)
                        ON CONFLICT (event_id) DO NOTHING
                        """)
                .param("id", eventId)
                .param("now", now.atOffset(ZoneOffset.UTC))
                .update() == 1;
    }

    public void saveOwner(UUID accountId, UUID ownerId) {
        jdbc.sql("""
                        INSERT INTO transactions.account_owner (account_id, owner_id) VALUES (:accountId, :ownerId)
                        ON CONFLICT (account_id) DO UPDATE SET owner_id = EXCLUDED.owner_id
                        """)
                .param("accountId", accountId)
                .param("ownerId", ownerId)
                .update();
    }

    /** Empty if the account is unknown; Optional.of(Optional.empty()) if it has no owner. */
    public Optional<Optional<UUID>> findOwner(UUID accountId) {
        return jdbc.sql("SELECT owner_id FROM transactions.account_owner WHERE account_id = :accountId")
                .param("accountId", accountId)
                .query((rs, n) -> Optional.ofNullable(rs.getObject("owner_id", UUID.class)))
                .optional();
    }

    public void save(Transaction tx) {
        jdbc.sql("""
                        INSERT INTO transactions.account_transaction
                            (id, account_id, owner_id, type, amount, balance_after, transfer_id, created_at)
                        VALUES (:id, :accountId, :ownerId, :type, :amount, :balanceAfter, :transferId, :createdAt)
                        ON CONFLICT (id) DO NOTHING
                        """)
                .param("id", tx.id())
                .param("accountId", tx.accountId())
                .param("ownerId", tx.ownerId())
                .param("type", tx.type())
                .param("amount", tx.amount())
                .param("balanceAfter", tx.balanceAfter())
                .param("transferId", tx.transferId())
                .param("createdAt", tx.createdAt().atOffset(ZoneOffset.UTC))
                .update();
    }

    /** Newest first. */
    public List<Transaction> findByAccountId(UUID accountId) {
        return jdbc.sql("""
                        SELECT id, account_id, owner_id, type, amount, balance_after, transfer_id, created_at
                        FROM transactions.account_transaction
                        WHERE account_id = :accountId
                        ORDER BY created_at DESC, id
                        """)
                .param("accountId", accountId)
                .query(ROW_MAPPER)
                .list();
    }
}
