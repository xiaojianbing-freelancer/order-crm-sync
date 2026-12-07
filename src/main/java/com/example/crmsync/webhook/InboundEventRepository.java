package com.example.crmsync.webhook;

import org.springframework.data.jpa.repository.JpaRepository;

public interface InboundEventRepository extends JpaRepository<InboundEvent, String> {
}
