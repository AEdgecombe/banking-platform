package com.example.transactions.web;

import com.example.platform.events.EventEnvelope;
import com.example.platform.security.Caller;
import com.example.transactions.model.Transaction;
import com.example.transactions.service.EventHandler;
import com.example.transactions.service.HistoryService;
import com.fasterxml.jackson.core.JsonProcessingException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
public class TransactionController {

    private final HistoryService history;
    private final EventHandler events;

    public TransactionController(HistoryService history, EventHandler events) {
        this.history = history;
        this.events = events;
    }

    /** Newest first. The same shape account-service used to return before week 6. */
    @GetMapping("/api/accounts/{id}/transactions")
    public List<TransactionResponse> history(Caller caller, @PathVariable UUID id) {
        return history.history(caller, id).stream().map(TransactionResponse::from).toList();
    }

    /** From account-service's outbox. Guarded by InternalTokenFilter; never routed from outside. */
    @PostMapping("/internal/events")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void receive(@RequestBody EventEnvelope event) throws JsonProcessingException {
        events.handle(event);
    }

    public record TransactionResponse(UUID id, String type, BigDecimal amount, BigDecimal balanceAfter,
                                      UUID transferId, Instant createdAt) {
        static TransactionResponse from(Transaction t) {
            return new TransactionResponse(t.id(), t.type(), t.amount(), t.balanceAfter(), t.transferId(),
                    t.createdAt());
        }
    }
}
