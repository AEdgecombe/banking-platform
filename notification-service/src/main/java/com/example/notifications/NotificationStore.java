package com.example.notifications;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Repository
public class NotificationStore {

    public record Notification(UUID id, UUID userId, String message, Instant createdAt) {
    }

    private final JdbcClient jdbc;

    public NotificationStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** false if this event was handled before. */
    public boolean markProcessed(UUID eventId, Instant now) {
        return jdbc.sql("""
                        INSERT INTO notifications.processed_event (event_id, processed_at) VALUES (:id, :now)
                        ON CONFLICT (event_id) DO NOTHING
                        """)
                .param("id", eventId)
                .param("now", now.atOffset(ZoneOffset.UTC))
                .update() == 1;
    }

    public void save(Notification n) {
        jdbc.sql("""
                        INSERT INTO notifications.notification (id, user_id, message, created_at)
                        VALUES (:id, :userId, :message, :createdAt)
                        """)
                .param("id", n.id())
                .param("userId", n.userId())
                .param("message", n.message())
                .param("createdAt", n.createdAt().atOffset(ZoneOffset.UTC))
                .update();
    }

    /** Newest first, at most limit. */
    public List<Notification> findByUser(UUID userId, int limit) {
        return jdbc.sql("""
                        SELECT id, user_id, message, created_at FROM notifications.notification
                        WHERE user_id = :userId ORDER BY created_at DESC, id LIMIT :limit
                        """)
                .param("userId", userId)
                .param("limit", limit)
                .query((rs, n) -> new Notification(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class),
                        rs.getString("message"), rs.getObject("created_at", OffsetDateTime.class).toInstant()))
                .list();
    }
}
