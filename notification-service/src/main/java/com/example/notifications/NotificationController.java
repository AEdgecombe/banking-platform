package com.example.notifications;

import com.example.notifications.NotificationStore.Notification;
import com.example.platform.events.EventEnvelope;
import com.example.platform.security.Caller;
import com.fasterxml.jackson.core.JsonProcessingException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class NotificationController {

    private final NotificationStore store;
    private final Notifier notifier;

    public NotificationController(NotificationStore store, Notifier notifier) {
        this.store = store;
        this.notifier = notifier;
    }

    /** The caller's own latest 50, newest first. */
    @GetMapping("/api/notifications")
    @Transactional(readOnly = true)
    public List<Notification> mine(Caller caller) {
        return store.findByUser(caller.userId(), 50);
    }

    /** From account-service's outbox. Guarded by InternalTokenFilter; never routed from outside. */
    @PostMapping("/internal/events")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void receive(@RequestBody EventEnvelope event) throws JsonProcessingException {
        notifier.handle(event);
    }
}
