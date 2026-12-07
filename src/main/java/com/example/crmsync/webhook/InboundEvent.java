package com.example.crmsync.webhook;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "crm_inbound_events")
public class InboundEvent {

    @Id
    private String eventId;

    @Column(nullable = false)
    private String type;

    @Column(nullable = false)
    private Instant receivedAt = Instant.now();

    protected InboundEvent() {
    }

    public InboundEvent(String eventId, String type) {
        this.eventId = eventId;
        this.type = type;
    }
}
