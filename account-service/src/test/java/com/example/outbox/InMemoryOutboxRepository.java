package com.example.outbox;

import com.example.platform.events.EventTypes;
import com.example.platform.events.TransactionRecorded;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/** Test double for service unit tests: just remembers what was published. */
public class InMemoryOutboxRepository implements OutboxRepository {

    public static final ObjectMapper JSON = JsonMapper.builder().findAndAddModules().build();

    private final List<OutboxEvent> events = new CopyOnWriteArrayList<>();

    @Override
    public void add(OutboxEvent event, Instant nextAttemptAt) {
        events.add(event);
    }

    @Override
    public List<OutboxEvent> claimDue(Instant now, int limit) {
        throw new UnsupportedOperationException("relay is tested against PostgreSQL");
    }

    @Override
    public void markSent(UUID id, Instant sentAt) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void markFailed(UUID id, String error, Instant nextAttemptAt) {
        throw new UnsupportedOperationException();
    }

    @Override
    public long countPending() {
        return events.size();
    }

    public List<OutboxEvent> events() {
        return List.copyOf(events);
    }

    /** The history lines published for one account. */
    public List<TransactionRecorded> recorded(UUID accountId) {
        return events.stream()
                .filter(e -> e.type().equals(EventTypes.TRANSACTION_RECORDED) && e.destination().equals("transactions"))
                .map(e -> read(e.payload()))
                .filter(t -> t.accountId().equals(accountId))
                .toList();
    }

    private static TransactionRecorded read(String payload) {
        try {
            return JSON.readValue(payload, TransactionRecorded.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
