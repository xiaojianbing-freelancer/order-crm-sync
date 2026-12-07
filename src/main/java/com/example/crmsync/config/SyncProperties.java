package com.example.crmsync.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "sync")
public record SyncProperties(Crm crm, Outbox outbox, Webhook webhook) {

    public record Crm(String baseUrl, String apiToken, Duration connectTimeout, Duration readTimeout) {
    }

    /**
     * @param batchSize     events claimed per poll
     * @param maxAttempts   after this many failures an event is parked as DEAD
     * @param initialBackoff first retry delay; doubles each attempt
     * @param maxBackoff    cap for the delay
     */
    public record Outbox(boolean relayEnabled, int batchSize, int maxAttempts, Duration initialBackoff,
                         Duration maxBackoff) {
    }

    public record Webhook(String secret, Duration tolerance) {
    }
}
