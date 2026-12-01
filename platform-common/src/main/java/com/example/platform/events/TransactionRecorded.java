package com.example.platform.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One line of an account's history. A transfer produces two (TRANSFER_OUT and TRANSFER_IN)
 * sharing transferId. type is DEPOSIT, WITHDRAWAL, TRANSFER_IN or TRANSFER_OUT.
 */
public record TransactionRecorded(UUID transactionId, UUID accountId, UUID ownerId, String type,
                                  BigDecimal amount, BigDecimal balanceAfter, UUID transferId,
                                  Instant occurredAt) {
}
