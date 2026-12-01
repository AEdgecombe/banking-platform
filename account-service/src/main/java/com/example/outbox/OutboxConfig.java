package com.example.outbox;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Turns on the relay's schedule. Kept off the application class so test slices such as
 * @WebMvcTest don't start a scheduler thread.
 */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(OutboxProperties.class)
class OutboxConfig {
}
