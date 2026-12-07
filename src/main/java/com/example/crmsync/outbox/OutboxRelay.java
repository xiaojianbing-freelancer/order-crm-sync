package com.example.crmsync.outbox;

import com.example.crmsync.config.SyncProperties;
import com.example.crmsync.crm.CrmClient;
import com.example.crmsync.crm.CrmException;
import com.example.crmsync.order.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Claims due outbox events and pushes due events to the CRM with exponential backoff. */
@Component
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxRepository outbox;
    private final OrderRepository orders;
    private final CrmClient crm;
    private final SyncProperties.Outbox config;

    public OutboxRelay(OutboxRepository outbox, OrderRepository orders, CrmClient crm, SyncProperties props) {
        this.outbox = outbox;
        this.orders = orders;
        this.crm = crm;
        this.config = props.outbox();
    }

    /** @return number of events attempted */
    @Transactional
    public int relayBatch() {
        List<OutboxEvent> due = outbox.claimDue(config.batchSize());
        for (OutboxEvent event : due) {
            try {
                CrmClient.DealResponse deal = crm.upsertDeal(event.getAggregateRef(), event.getPayload(),
                        "outbox-" + event.getId());
                event.markSent();
                orders.findByExternalRef(event.getAggregateRef()).ifPresent(o -> o.recordCrmSync(deal.id()));
                log.info("Outbox {} -> CRM deal {} (attempt {})", event.getId(), deal.id(), event.getAttempts() + 1);
            } catch (CrmException e) {
                Duration backoff = backoff(event.getAttempts() + 1);
                event.markFailed(e.getMessage(), e.isRetryable(), config.maxAttempts(), backoff);
                if (event.getStatus() == OutboxStatus.DEAD) {
                    log.error("Outbox {} parked as DEAD after {} attempts: {}", event.getId(), event.getAttempts(),
                            e.getMessage());
                } else {
                    log.warn("Outbox {} failed (attempt {}), retry in {}: {}", event.getId(), event.getAttempts(),
                            backoff, e.getMessage());
                }
            }
        }
        return due.size();
    }

    int batchSize() {
        return config.batchSize();
    }

    /** initial * 2^(attempt-1), capped, with up to 20% jitter so retries from many events don't align. */
    Duration backoff(int attempt) {
        long base = config.initialBackoff().toMillis() << Math.min(attempt - 1, 20);
        long capped = Math.min(base, config.maxBackoff().toMillis());
        long jitter = (long) (capped * 0.2 * ThreadLocalRandom.current().nextDouble());
        return Duration.ofMillis(capped + jitter);
    }
}
