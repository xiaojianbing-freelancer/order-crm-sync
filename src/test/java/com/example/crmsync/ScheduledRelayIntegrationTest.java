package com.example.crmsync;

import com.example.crmsync.order.OrderRepository;
import com.example.crmsync.outbox.OutboxRepository;
import com.example.crmsync.outbox.OutboxStatus;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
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
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** End-to-end with the real scheduler running, exactly like production. */
@SpringBootTest(properties = {"sync.outbox.relay-enabled=true", "sync.outbox.poll-interval=100ms"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
@DirtiesContext // the container is per-class, so the Spring context must not outlive it
class ScheduledRelayIntegrationTest {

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
    @Autowired OutboxRepository outbox;
    @Autowired OrderRepository orders;

    @Test
    void backgroundRelaySyncsEachOrderExactlyOnce() throws Exception {
        crm.stubFor(put(urlPathMatching("/crm/v1/deals/.*")).willReturn(okJson("{\"id\":\"deal_1\",\"stage\":\"open\"}")));
        for (int i = 0; i < 3; i++) {
            mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content("""
                    {"customerName":"Jane Doe","customerEmail":"jane@example.com","amountMinor":1000,"currency":"USD"}
                    """));
        }

        await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> assertThat(outbox.countByStatus(OutboxStatus.SENT)).isEqualTo(3));
        Thread.sleep(500); // give a buggy relay the chance to resend
        crm.verify(3, putRequestedFor(anyUrl()));
        assertThat(orders.findAll()).allSatisfy(o -> assertThat(o.getCrmDealId()).isEqualTo("deal_1"));
    }
}
