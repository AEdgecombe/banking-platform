package com.example.notifications;

import com.example.platform.events.EventEnvelope;
import com.example.platform.events.EventTypes;
import com.example.platform.events.TransactionRecorded;
import com.example.notifications.NotificationStore.Notification;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/**
 * Turns account events into messages for the account's owner. For now a message is stored and
 * logged; sending it by email (SES) is a later step. Redelivered events are skipped.
 */
@Service
public class Notifier {

    private static final Logger log = LoggerFactory.getLogger(Notifier.class);

    private final NotificationStore store;
    private final ObjectMapper json;
    private final Clock clock;
    private final Counter sent;

    public Notifier(NotificationStore store, ObjectMapper json, Clock clock, MeterRegistry meters) {
        this.store = store;
        this.json = json;
        this.clock = clock;
        this.sent = Counter.builder("notifications.sent").description("Notifications created").register(meters);
    }

    @Transactional
    public void handle(EventEnvelope event) throws JsonProcessingException {
        if (!store.markProcessed(event.eventId(), clock.instant())) {
            return;
        }
        if (!EventTypes.TRANSACTION_RECORDED.equals(event.type())) {
            return;
        }
        var t = json.treeToValue(event.payload(), TransactionRecorded.class);
        if (t.ownerId() == null) {
            return; // accounts from before logins have nobody to tell
        }
        var message = message(t);
        store.save(new Notification(UUID.randomUUID(), t.ownerId(), message, clock.instant()));
        sent.increment();
        log.info("Notify user {}: {}", t.ownerId(), message);
    }

    static String message(TransactionRecorded t) {
        var account = "account " + t.accountId().toString().substring(0, 8);
        return switch (t.type()) {
            case "DEPOSIT" -> "Deposit of " + t.amount() + " into " + account + ". Balance " + t.balanceAfter() + ".";
            case "WITHDRAWAL" -> "Withdrawal of " + t.amount() + " from " + account + ". Balance " + t.balanceAfter() + ".";
            case "TRANSFER_IN" -> "You received " + t.amount() + " into " + account + ". Balance " + t.balanceAfter() + ".";
            case "TRANSFER_OUT" -> "You sent " + t.amount() + " from " + account + ". Balance " + t.balanceAfter() + ".";
            default -> t.type() + " of " + t.amount() + " on " + account + ".";
        };
    }
}
