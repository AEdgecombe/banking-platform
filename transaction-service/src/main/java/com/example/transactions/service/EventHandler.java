package com.example.transactions.service;

import com.example.platform.events.AccountOpened;
import com.example.platform.events.EventEnvelope;
import com.example.platform.events.EventTypes;
import com.example.platform.events.TransactionRecorded;
import com.example.transactions.model.Transaction;
import com.example.transactions.repository.TransactionStore;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/**
 * Applies events from account-service. The processed_event row and the change it causes commit
 * together, so a redelivered event is a no-op. Unknown types are acknowledged and skipped, so
 * account-service can add new events without breaking this service.
 */
@Service
public class EventHandler {

    private static final Logger log = LoggerFactory.getLogger(EventHandler.class);

    private final TransactionStore store;
    private final ObjectMapper json;
    private final Clock clock;

    public EventHandler(TransactionStore store, ObjectMapper json, Clock clock) {
        this.store = store;
        this.json = json;
        this.clock = clock;
    }

    @Transactional
    public void handle(EventEnvelope event) throws JsonProcessingException {
        if (!store.markProcessed(event.eventId(), clock.instant())) {
            log.debug("Skipping {} {}: already handled", event.type(), event.eventId());
            return;
        }
        switch (event.type()) {
            case EventTypes.ACCOUNT_OPENED -> {
                var opened = json.treeToValue(event.payload(), AccountOpened.class);
                store.saveOwner(opened.accountId(), opened.ownerId());
            }
            case EventTypes.TRANSACTION_RECORDED -> {
                var t = json.treeToValue(event.payload(), TransactionRecorded.class);
                store.save(new Transaction(t.transactionId(), t.accountId(), t.ownerId(), t.type(), t.amount(),
                        t.balanceAfter(), t.transferId(), t.occurredAt()));
            }
            default -> log.info("Ignoring event type {} ({})", event.type(), event.eventId());
        }
    }
}
