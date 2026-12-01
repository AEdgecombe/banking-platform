package com.example.platform.events;

import java.util.UUID;

/** ownerId is null for accounts opened before logins existed. */
public record AccountOpened(UUID accountId, UUID ownerId, String ownerName) {
}
