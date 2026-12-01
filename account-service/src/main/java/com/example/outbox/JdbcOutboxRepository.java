package com.example.outbox;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Repository
public class JdbcOutboxRepository implements OutboxRepository {

    private static final RowMapper<OutboxEvent> ROW_MAPPER = (rs, rowNum) -> new OutboxEvent(
            rs.getObject("id", UUID.class),
            rs.getObject("event_id", UUID.class),
            rs.getString("destination"),
            rs.getString("event_type"),
            rs.getString("payload"),
            rs.getString("request_id"),
            rs.getObject("created_at", OffsetDateTime.class).toInstant(),
            rs.getInt("attempts"));

    private final JdbcClient jdbc;

    public JdbcOutboxRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void add(OutboxEvent event, Instant nextAttemptAt) {
        jdbc.sql("""
                        INSERT INTO accounts.outbox_event
                            (id, event_id, destination, event_type, payload, request_id, created_at, next_attempt_at)
                        VALUES (:id, :eventId, :destination, :type, CAST(:payload AS jsonb), :requestId, :createdAt, :next)
                        """)
                .param("id", event.id())
                .param("eventId", event.eventId())
                .param("destination", event.destination())
                .param("type", event.type())
                .param("payload", event.payload())
                .param("requestId", event.requestId())
                .param("createdAt", utc(event.createdAt()))
                .param("next", utc(nextAttemptAt))
                .update();
    }

    @Override
    public List<OutboxEvent> claimDue(Instant now, int limit) {
        return jdbc.sql("""
                        SELECT id, event_id, destination, event_type, payload::text AS payload, request_id,
                               created_at, attempts
                        FROM accounts.outbox_event
                        WHERE sent_at IS NULL AND next_attempt_at <= :now
                        ORDER BY created_at
                        LIMIT :limit
                        FOR UPDATE SKIP LOCKED
                        """)
                .param("now", utc(now))
                .param("limit", limit)
                .query(ROW_MAPPER)
                .list();
    }

    @Override
    public void markSent(UUID id, Instant sentAt) {
        jdbc.sql("UPDATE accounts.outbox_event SET sent_at = :sentAt, last_error = NULL WHERE id = :id")
                .param("id", id)
                .param("sentAt", utc(sentAt))
                .update();
    }

    @Override
    public void markFailed(UUID id, String error, Instant nextAttemptAt) {
        jdbc.sql("""
                        UPDATE accounts.outbox_event
                        SET attempts = attempts + 1, last_error = :error, next_attempt_at = :next
                        WHERE id = :id
                        """)
                .param("id", id)
                .param("error", error)
                .param("next", utc(nextAttemptAt))
                .update();
    }

    @Override
    public long countPending() {
        return jdbc.sql("SELECT count(*) FROM accounts.outbox_event WHERE sent_at IS NULL").query(Long.class).single();
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
