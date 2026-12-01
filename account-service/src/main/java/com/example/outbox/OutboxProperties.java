package com.example.outbox;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Map;

/**
 * @param destinations base URL per destination name, e.g. transactions -> http://transaction-service:8083.
 *                     Events go to {url}/internal/events.
 * @param pollInterval how often the relay looks for due rows
 * @param batchSize    rows claimed per round
 */
@ConfigurationProperties("banking.outbox")
public record OutboxProperties(Map<String, String> destinations, Duration pollInterval, int batchSize) {

    public OutboxProperties {
        destinations = destinations == null ? Map.of() : Map.copyOf(destinations);
        pollInterval = pollInterval == null ? Duration.ofMillis(500) : pollInterval;
        batchSize = batchSize <= 0 ? 50 : batchSize;
    }
}
