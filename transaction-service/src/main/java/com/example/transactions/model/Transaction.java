package com.example.transactions.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One line in an account's history, as account-service recorded it. */
public record Transaction(UUID id, UUID accountId, UUID ownerId, String type, BigDecimal amount,
                          BigDecimal balanceAfter, UUID transferId, Instant createdAt) {
}
