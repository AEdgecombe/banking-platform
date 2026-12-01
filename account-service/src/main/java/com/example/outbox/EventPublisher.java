package com.example.outbox;

import com.example.platform.web.RequestIdFilter;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/**
 * Records an event for later delivery. MANDATORY: it must join the caller's transaction, so
 * the event and the change it describes commit or roll back together.
 */
@Service
public class EventPublisher {

    private final OutboxRepository outbox;
    private final ObjectMapper json;
    private final Clock clock;

    public EventPublisher(OutboxRepository outbox, ObjectMapper json, Clock clock) {
        this.outbox = outbox;
        this.json = json;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void publish(String type, Object payload, String... destinations) {
        String body;
        try {
            body = json.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialise " + type, e);
        }
        var eventId = UUID.randomUUID();
        var now = clock.instant();
        for (var destination : destinations) {
            outbox.add(new OutboxEvent(UUID.randomUUID(), eventId, destination, type, body,
                    RequestIdFilter.current(), now, 0), now);
        }
    }
}
