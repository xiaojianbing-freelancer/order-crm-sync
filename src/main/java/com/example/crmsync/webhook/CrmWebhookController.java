package com.example.crmsync.webhook;

import com.example.crmsync.order.OrderService;
import com.example.crmsync.order.OrderStatus;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.Map;

/**
 * Receives deal updates from the CRM (e.g. a sales rep marks a deal "closed_won") and reflects them on the
 * order. Body: {"eventId":"...","type":"deal.stage_changed","externalId":"ORD-...","stage":"closed_won"}
 */
@RestController
@RequestMapping("/api/crm")
public class CrmWebhookController {

    private final WebhookSignatureVerifier verifier;
    private final InboundEventRepository inbound;
    private final OrderService orders;
    private final ObjectMapper mapper;

    public CrmWebhookController(WebhookSignatureVerifier verifier, InboundEventRepository inbound,
                                OrderService orders, ObjectMapper mapper) {
        this.verifier = verifier;
        this.inbound = inbound;
        this.orders = orders;
        this.mapper = mapper;
    }

    @PostMapping("/webhook")
    @Transactional
    public Map<String, String> receive(@RequestHeader("X-Timestamp") String timestamp,
                                       @RequestHeader("X-Signature") String signature,
                                       @RequestBody String rawBody) throws IOException {
        verifier.verify(rawBody, timestamp, signature);
        JsonNode event = mapper.readTree(rawBody);
        String eventId = event.path("eventId").asText();
        String type = event.path("type").asText();
        if (eventId.isBlank()) {
            throw new IllegalArgumentException("eventId is required");
        }
        if (inbound.existsById(eventId)) {
            return Map.of("result", "duplicate");
        }
        String result = "ignored";
        if ("deal.stage_changed".equals(type)) {
            OrderStatus status = switch (event.path("stage").asText()) {
                case "closed_won" -> OrderStatus.CONFIRMED;
                case "closed_lost" -> OrderStatus.CANCELLED;
                default -> null;
            };
            if (status != null) {
                result = orders.applyCrmStage(event.path("externalId").asText(), status) ? "applied" : "unknown_order";
            }
        }
        inbound.save(new InboundEvent(eventId, type));
        return Map.of("result", result);
    }
}
