package com.example.outbox;

import com.example.platform.events.EventEnvelope;
import com.example.platform.internal.InternalTokenFilter;
import com.example.platform.web.RequestIdFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;

/**
 * Delivers outbox rows: POST {destination}/internal/events. A row is marked sent only after a
 * 2xx, so delivery is at least once and receivers dedupe on eventId. A failed row is retried
 * with backoff (1s, 2s, 4s ... up to 1 minute) and never blocks other rows.
 */
@Component
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
    private static final Duration MAX_BACKOFF = Duration.ofMinutes(1);

    private final OutboxRepository outbox;
    private final OutboxProperties properties;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final Clock clock;
    private final RestClient http;
    private final String internalToken;
    private final Counter delivered;
    private final Counter failed;

    public OutboxRelay(OutboxRepository outbox, OutboxProperties properties, TransactionTemplate tx,
                       ObjectMapper json, Clock clock, MeterRegistry meters,
                       @Value("${banking.internal.token:}") String internalToken) {
        this.outbox = outbox;
        this.properties = properties;
        this.tx = tx;
        this.json = json;
        this.clock = clock;
        this.internalToken = internalToken;
        var timeouts = new SimpleClientHttpRequestFactory();
        timeouts.setConnectTimeout(Duration.ofSeconds(2));
        timeouts.setReadTimeout(Duration.ofSeconds(5));
        this.http = RestClient.builder().requestFactory(timeouts).build();
        this.delivered = Counter.builder("outbox.delivered").description("Events delivered").register(meters);
        this.failed = Counter.builder("outbox.delivery.failures").description("Failed delivery attempts").register(meters);
        Gauge.builder("outbox.pending", outbox, OutboxRepository::countPending)
                .description("Events not delivered yet").register(meters);
    }

    @Scheduled(fixedDelayString = "${banking.outbox.poll-interval:500ms}")
    public void relay() {
        int handled;
        do {
            handled = tx.execute(status -> relayBatch());
        } while (handled == properties.batchSize());
    }

    /** One batch inside one transaction, so claimed rows stay locked until marked. */
    int relayBatch() {
        var now = clock.instant();
        var due = outbox.claimDue(now, properties.batchSize());
        // After one failure, don't wait out the timeout again for the same destination this round.
        var down = new HashSet<String>();
        for (var event : due) {
            if (down.contains(event.destination())) {
                outbox.markFailed(event.id(), "Skipped: destination failed earlier in this batch", retryAt(event, now));
            } else if (!deliver(event, now)) {
                down.add(event.destination());
            }
        }
        return due.size();
    }

    private static Instant retryAt(OutboxEvent event, Instant now) {
        var backoff = Duration.ofSeconds(1L << Math.min(event.attempts(), 6));
        return now.plus(backoff.compareTo(MAX_BACKOFF) > 0 ? MAX_BACKOFF : backoff);
    }

    /** true if delivered. */
    private boolean deliver(OutboxEvent event, Instant now) {
        var baseUrl = properties.destinations().get(event.destination());
        MDC.put(RequestIdFilter.MDC_KEY, event.requestId());
        try {
            if (baseUrl == null) {
                throw new IllegalStateException("No URL configured for destination " + event.destination());
            }
            var envelope = new EventEnvelope(event.eventId(), event.type(), event.requestId(), event.createdAt(),
                    json.readTree(event.payload()));
            var request = http.post().uri(baseUrl + "/internal/events")
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(InternalTokenFilter.HEADER, internalToken)
                    .body(envelope);
            if (event.requestId() != null) {
                request = request.header(RequestIdFilter.HEADER, event.requestId());
            }
            request.retrieve().toBodilessEntity();
            outbox.markSent(event.id(), now);
            delivered.increment();
            return true;
        } catch (Exception e) {
            var next = retryAt(event, now);
            var error = e.getClass().getSimpleName() + ": " + e.getMessage();
            outbox.markFailed(event.id(), error.length() > 500 ? error.substring(0, 500) : error, next);
            failed.increment();
            log.warn("Delivering {} {} to {} failed (attempt {}), retrying at {}: {}", event.type(), event.eventId(),
                    event.destination(), event.attempts() + 1, next, error);
            return false;
        } finally {
            MDC.remove(RequestIdFilter.MDC_KEY);
        }
    }
}
