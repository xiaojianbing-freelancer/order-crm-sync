package com.example.crmsync.outbox;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface OutboxRepository extends JpaRepository<OutboxEvent, Long> {

    /**
     * Claims due events. FOR UPDATE SKIP LOCKED lets several app instances run the relay concurrently
     * without sending the same event twice and without blocking each other.
     */
    @Query(value = """
            SELECT * FROM outbox_events
            WHERE status = 'PENDING' AND next_attempt_at <= now()
            ORDER BY id
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxEvent> claimDue(int limit);

    List<OutboxEvent> findByStatusOrderByIdDesc(OutboxStatus status);

    long countByStatus(OutboxStatus status);
}
