package com.example.crmsync.outbox;

import com.example.crmsync.crm.CrmDealPayload;
import com.example.crmsync.order.Order;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumMap;
import java.util.Map;
import java.util.NoSuchElementException;

@Service
public class OutboxService {

    private final OutboxRepository repository;
    private final ObjectMapper mapper;

    public OutboxService(OutboxRepository repository, ObjectMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    /** Must join the caller's transaction so the event commits (or rolls back) with the order change. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueueUpsert(Order order) {
        try {
            String payload = mapper.writeValueAsString(CrmDealPayload.from(order));
            repository.save(new OutboxEvent(order.getExternalRef(), "deal.upsert", payload));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialise outbox payload", e);
        }
    }

    @Transactional(readOnly = true)
    public Map<OutboxStatus, Long> stats() {
        Map<OutboxStatus, Long> stats = new EnumMap<>(OutboxStatus.class);
        for (OutboxStatus s : OutboxStatus.values()) {
            stats.put(s, repository.countByStatus(s));
        }
        return stats;
    }

    @Transactional
    public OutboxEvent retry(long id) {
        OutboxEvent event = repository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("Outbox event " + id + " not found"));
        if (event.getStatus() != OutboxStatus.DEAD) {
            throw new IllegalStateException("Only DEAD events can be retried, event " + id + " is " + event.getStatus());
        }
        event.requeue();
        return event;
    }
}
