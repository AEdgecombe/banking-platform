package com.example.platform.events;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

/**
 * What account-service's outbox sends to other services at POST /internal/events. Receivers
 * dispatch on type and must ignore an eventId they have already handled, because delivery is
 * at least once.
 */
public record EventEnvelope(UUID eventId, String type, String requestId, Instant occurredAt, JsonNode payload) {
}
