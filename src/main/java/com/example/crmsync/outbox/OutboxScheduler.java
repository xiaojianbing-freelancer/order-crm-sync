package com.example.crmsync.outbox;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Separate bean on purpose: calling {@link OutboxRelay#relayBatch()} through the Spring proxy is what makes
 * it transactional. A self-invoked @Transactional method would silently run without a transaction.
 */
@Component
@ConditionalOnProperty(name = "sync.outbox.relay-enabled", havingValue = "true", matchIfMissing = true)
public class OutboxScheduler {

    private final OutboxRelay relay;

    public OutboxScheduler(OutboxRelay relay) {
        this.relay = relay;
    }

    @Scheduled(fixedDelayString = "${sync.outbox.poll-interval:1s}")
    public void poll() {
        int processed;
        do {
            processed = relay.relayBatch();
        } while (processed > 0 && !Thread.currentThread().isInterrupted() && processed == relay.batchSize());
    }
}
