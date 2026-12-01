package com.example.notifications;

import com.example.platform.events.TransactionRecorded;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class NotifierTest {

    @Test
    void messageSaysWhatHappenedAndTheNewBalance() {
        var account = UUID.fromString("12345678-0000-0000-0000-000000000000");
        var in = new TransactionRecorded(UUID.randomUUID(), account, UUID.randomUUID(), "TRANSFER_IN",
                new BigDecimal("40.00"), new BigDecimal("140.00"), UUID.randomUUID(), Instant.now());

        assertThat(Notifier.message(in)).isEqualTo("You received 40.00 into account 12345678. Balance 140.00.");
    }
}
