package com.example.crmsync.outbox;

import com.example.crmsync.config.SyncProperties;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class BackoffTest {

    private final SyncProperties props = new SyncProperties(null,
            new SyncProperties.Outbox(false, 10, 6, Duration.ofSeconds(2), Duration.ofMinutes(5)), null);
    private final OutboxRelay relay = new OutboxRelay(null, null, null, props);

    @Test
    void doublesEachAttemptWithJitterAndIsCapped() {
        assertThat(relay.backoff(1)).isBetween(Duration.ofSeconds(2), Duration.ofMillis(2400));
        assertThat(relay.backoff(2)).isBetween(Duration.ofSeconds(4), Duration.ofMillis(4800));
        assertThat(relay.backoff(5)).isBetween(Duration.ofSeconds(32), Duration.ofMillis(38400));
        assertThat(relay.backoff(30)).isBetween(Duration.ofMinutes(5), Duration.ofMinutes(6));
    }
}
