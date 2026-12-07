package com.example.crmsync;

import com.example.crmsync.order.OrderRepository;
import com.example.crmsync.order.OrderStatus;
import com.example.crmsync.outbox.OutboxEvent;
import com.example.crmsync.outbox.OutboxRelay;
import com.example.crmsync.outbox.OutboxRepository;
import com.example.crmsync.outbox.OutboxStatus;
import com.example.crmsync.webhook.InboundEventRepository;
import com.example.crmsync.webhook.WebhookSignatureVerifier;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
@DirtiesContext // the container is per-class, so the Spring context must not outlive it
class OrderCrmSyncIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @RegisterExtension
    static WireMockExtension crm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @DynamicPropertySource
    static void crmUrl(DynamicPropertyRegistry registry) {
        registry.add("sync.crm.base-url", crm::baseUrl);
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired OutboxRelay relay;
    @Autowired OutboxRepository outbox;
    @Autowired OrderRepository orders;
    @Autowired InboundEventRepository inbound;
    @Autowired WebhookSignatureVerifier signer;

    @BeforeEach
    void reset() {
        outbox.deleteAll();
        inbound.deleteAll();
        orders.deleteAll();
    }

    @Test
    void orderIsPushedToCrmAsIdempotentUpsert() throws Exception {
        stubCrmOk();
        JsonNode order = createOrder();
        String ref = order.get("externalRef").asText();

        // Nothing is sent during the HTTP request itself.
        crm.verify(0, putRequestedFor(anyUrl()));
        assertThat(outbox.countByStatus(OutboxStatus.PENDING)).isEqualTo(1);

        assertThat(relay.relayBatch()).isEqualTo(1);

        crm.verify(putRequestedFor(urlEqualTo("/crm/v1/deals/" + ref))
                .withHeader("Authorization", equalTo("Bearer demo-token"))
                .withHeader("Idempotency-Key", matching("outbox-\\d+"))
                .withRequestBody(matchingJsonPath("$.amount", equalTo("49.9")))
                .withRequestBody(matchingJsonPath("$.stage", equalTo("open")))
                .withRequestBody(matchingJsonPath("$.contact.email", equalTo("jane@example.com"))));
        assertThat(outbox.countByStatus(OutboxStatus.SENT)).isEqualTo(1);
        mvc.perform(get("/api/orders/{id}", order.get("id").asLong()))
                .andExpect(jsonPath("$.crmDealId").value("deal_42"));
    }

    @Test
    void crmOutageIsRetriedUntilItRecovers() throws Exception {
        crm.stubFor(put(urlPathMatching("/crm/v1/deals/.*")).inScenario("flaky").whenScenarioStateIs(STARTED)
                .willReturn(aResponse().withStatus(503)).willSetStateTo("recovered"));
        crm.stubFor(put(urlPathMatching("/crm/v1/deals/.*")).inScenario("flaky").whenScenarioStateIs("recovered")
                .willReturn(okJson("{\"id\":\"deal_7\",\"stage\":\"open\"}")));

        createOrder(); // checkout succeeds even though the CRM is down
        relay.relayBatch();
        OutboxEvent afterFailure = outbox.findAll().get(0);
        assertThat(afterFailure.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(afterFailure.getAttempts()).isEqualTo(1);
        assertThat(afterFailure.getLastError()).contains("503");

        Thread.sleep(30); // wait out the (test-sized) backoff
        relay.relayBatch();
        assertThat(outbox.findAll().get(0).getStatus()).isEqualTo(OutboxStatus.SENT);
        crm.verify(2, putRequestedFor(anyUrl()));
    }

    @Test
    void clientErrorGoesStraightToDeadAndCanBeReplayed() throws Exception {
        crm.stubFor(put(anyUrl()).willReturn(aResponse().withStatus(422).withBody("{\"error\":\"invalid email\"}")));
        createOrder();
        relay.relayBatch();

        OutboxEvent dead = outbox.findAll().get(0);
        assertThat(dead.getStatus()).isEqualTo(OutboxStatus.DEAD);
        assertThat(dead.getAttempts()).isEqualTo(1);
        mvc.perform(get("/api/sync/stats")).andExpect(jsonPath("$.DEAD").value(1));

        stubCrmOk();
        mvc.perform(post("/api/sync/outbox/{id}/retry", dead.getId())).andExpect(jsonPath("$.status").value("PENDING"));
        relay.relayBatch();
        assertThat(outbox.findById(dead.getId())).get().extracting(OutboxEvent::getStatus).isEqualTo(OutboxStatus.SENT);
    }

    @Test
    void persistentOutageEndsInDeadAfterMaxAttempts() throws Exception {
        crm.stubFor(put(anyUrl()).willReturn(aResponse().withStatus(500)));
        createOrder();
        for (int i = 0; i < 3; i++) {
            relay.relayBatch();
            Thread.sleep(30);
        }
        OutboxEvent event = outbox.findAll().get(0);
        assertThat(event.getStatus()).isEqualTo(OutboxStatus.DEAD);
        assertThat(event.getAttempts()).isEqualTo(3);
    }

    @Test
    void concurrentRelaysNeverSendTheSameEventTwice() throws Exception {
        stubCrmOk();
        for (int i = 0; i < 40; i++) {
            createOrder();
        }
        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Callable<Integer>> workers = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            workers.add(() -> {
                int n = 0;
                int claimed;
                while ((claimed = relay.relayBatch()) > 0) {
                    n += claimed;
                }
                return n;
            });
        }
        int total = 0;
        for (var f : pool.invokeAll(workers)) {
            total += f.get();
        }
        pool.shutdown();

        assertThat(total).isEqualTo(40);
        crm.verify(40, putRequestedFor(anyUrl()));
        assertThat(outbox.countByStatus(OutboxStatus.SENT)).isEqualTo(40);
    }

    @Test
    void signedCrmWebhookUpdatesOrderWithoutEchoingBack() throws Exception {
        JsonNode order = createOrder();
        String ref = order.get("externalRef").asText();
        long outboxBefore = outbox.count();

        String body = "{\"eventId\":\"crm_evt_1\",\"type\":\"deal.stage_changed\",\"externalId\":\"" + ref
                + "\",\"stage\":\"closed_won\"}";
        sendWebhook(body, now()).andExpect(status().isOk()).andExpect(jsonPath("$.result").value("applied"));
        sendWebhook(body, now()).andExpect(jsonPath("$.result").value("duplicate"));

        assertThat(orders.findByExternalRef(ref)).get().extracting("status").isEqualTo(OrderStatus.CONFIRMED);
        assertThat(outbox.count()).isEqualTo(outboxBefore); // no sync loop
    }

    @Test
    void webhookWithBadSignatureOrOldTimestampIsRejected() throws Exception {
        String body = "{\"eventId\":\"crm_evt_2\",\"type\":\"deal.stage_changed\",\"externalId\":\"x\",\"stage\":\"closed_won\"}";
        mvc.perform(post("/api/crm/webhook").contentType(MediaType.APPLICATION_JSON).content(body)
                        .header("X-Timestamp", now()).header("X-Signature", "sha256=" + "00".repeat(32)))
                .andExpect(status().isUnauthorized());
        sendWebhook(body, now() - 3600).andExpect(status().isUnauthorized());
        assertThat(inbound.count()).isZero();
    }

    private void stubCrmOk() {
        crm.resetAll();
        crm.stubFor(put(urlPathMatching("/crm/v1/deals/.*"))
                .willReturn(okJson("{\"id\":\"deal_42\",\"stage\":\"open\"}")));
    }

    private JsonNode createOrder() throws Exception {
        String json = mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content("""
                        {"customerName":"Jane Doe","customerEmail":"jane@example.com","amountMinor":4990,"currency":"USD"}
                        """))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return mapper.readTree(json);
    }

    private ResultActions sendWebhook(String body, long ts) throws Exception {
        return mvc.perform(post("/api/crm/webhook").contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-Timestamp", ts).header("X-Signature", signer.signatureFor(ts, body)));
    }

    private static long now() {
        return System.currentTimeMillis() / 1000;
    }
}
