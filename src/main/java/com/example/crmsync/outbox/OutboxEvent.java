package com.example.crmsync.outbox;

import jakarta.persistence.*;

import java.time.Duration;
import java.time.Instant;

@Entity
@Table(name = "outbox_events")
public class OutboxEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String aggregateRef;

    @Column(nullable = false)
    private String eventType;

    /** Full snapshot of the order at the time of the change, so every send is an idempotent upsert. */
    @Column(nullable = false, columnDefinition = "text")
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OutboxStatus status = OutboxStatus.PENDING;

    @Column(nullable = false)
    private int attempts;

    @Column(nullable = false)
    private Instant nextAttemptAt = Instant.now();

    @Column(length = 1000)
    private String lastError;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    private Instant sentAt;

    protected OutboxEvent() {
    }

    public OutboxEvent(String aggregateRef, String eventType, String payload) {
        this.aggregateRef = aggregateRef;
        this.eventType = eventType;
        this.payload = payload;
    }

    void markSent() {
        status = OutboxStatus.SENT;
        sentAt = Instant.now();
        lastError = null;
    }

    void markFailed(String error, boolean retryable, int maxAttempts, Duration backoff) {
        attempts++;
        lastError = error == null ? null : error.substring(0, Math.min(error.length(), 1000));
        if (!retryable || attempts >= maxAttempts) {
            status = OutboxStatus.DEAD;
        } else {
            nextAttemptAt = Instant.now().plus(backoff);
        }
    }

    void requeue() {
        status = OutboxStatus.PENDING;
        attempts = 0;
        nextAttemptAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getAggregateRef() { return aggregateRef; }
    public String getEventType() { return eventType; }
    public String getPayload() { return payload; }
    public OutboxStatus getStatus() { return status; }
    public int getAttempts() { return attempts; }
    public Instant getNextAttemptAt() { return nextAttemptAt; }
    public String getLastError() { return lastError; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getSentAt() { return sentAt; }
}
