package com.example.outbox;

import java.time.Instant;
import java.util.UUID;

/** One pending delivery of one event to one destination. payload is JSON text. */
public record OutboxEvent(UUID id, UUID eventId, String destination, String type, String payload,
                          String requestId, Instant createdAt, int attempts) {
}
