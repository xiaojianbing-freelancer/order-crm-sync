package com.example.crmsync.outbox;

import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Operational endpoints: see what is stuck and replay it after fixing the cause. */
@RestController
@RequestMapping("/api/sync")
public class SyncController {

    private final OutboxService service;
    private final OutboxRepository repository;

    public SyncController(OutboxService service, OutboxRepository repository) {
        this.service = service;
        this.repository = repository;
    }

    @GetMapping("/stats")
    public Map<OutboxStatus, Long> stats() {
        return service.stats();
    }

    @GetMapping("/outbox")
    public List<OutboxEvent> list(@RequestParam(defaultValue = "DEAD") OutboxStatus status) {
        return repository.findByStatusOrderByIdDesc(status);
    }

    @PostMapping("/outbox/{id}/retry")
    public OutboxEvent retry(@PathVariable long id) {
        return service.retry(id);
    }
}
