package com.example.outbox;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface OutboxRepository {

    void add(OutboxEvent event, Instant nextAttemptAt);

    /**
     * Unsent rows that are due, oldest first, locked until the surrounding transaction ends.
     * Rows locked by another instance are skipped, so two copies of the service never send
     * the same row at the same time.
     */
    List<OutboxEvent> claimDue(Instant now, int limit);

    void markSent(UUID id, Instant sentAt);

    void markFailed(UUID id, String error, Instant nextAttemptAt);

    long countPending();
}
