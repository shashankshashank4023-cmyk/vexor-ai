package com.vexor.api.integration;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.vexor.api.security.HmacSignatureVerifier;
import com.vexor.api.service.WebhookIngestionService;
import com.vexor.domain.entity.PrReview;
import com.vexor.domain.repository.PrReviewRepository;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class WebhookPipelineIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("pgvector/pgvector:pg16");

    static WireMockServer wireMock = new WireMockServer(wireMockConfig().dynamicPort());

    @Autowired
    private WebhookIngestionService ingestionService;

    @Autowired
    private HmacSignatureVerifier hmacVerifier;

    @Autowired
    private PrReviewRepository prReviewRepository;

    @BeforeAll
    static void startWireMock() {
        wireMock.start();
        wireMock.stubFor(post(urlPathEqualTo("/v1/embeddings"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                        .withBody("{\"data\":[{\"embedding\":" + zeroVector1536() + ",\"index\":0}]}")));
        wireMock.stubFor(post(urlPathEqualTo("/v1/chat/completions"))
                .willReturn(aResponse()
                        .withStatus(504)
                        .withFixedDelay(250)));
    }

    @AfterAll
    static void stopWireMock() {
        wireMock.stop();
    }

    @DynamicPropertySource
    static void overrideProps(DynamicPropertyRegistry registry) {
        registry.add("spring.ai.openai.base-url", () -> wireMock.baseUrl());
        registry.add("spring.ai.openai.api-key", () -> "test-key");
    }

    @Test
    void enforcesDeliveryIdempotencyAndForcePushFencing() {
        String delivery1 = "gh-delivery-" + UUID.randomUUID();
        String payload1 = webhookJson(901, "sha-1111");
        String sig1 = hmacVerifier.sign(payload1.getBytes(StandardCharsets.UTF_8), "vexor-l7-secret");

        WebhookIngestionService.WebhookAck first = ingestionService.ingest(
                payload1.getBytes(StandardCharsets.UTF_8), delivery1, sig1);
        assertThat(first.deduplicated()).isFalse();

        // Duplicate X-GitHub-Delivery returns idempotently
        WebhookIngestionService.WebhookAck duplicate = ingestionService.ingest(
                payload1.getBytes(StandardCharsets.UTF_8), delivery1, sig1);
        assertThat(duplicate.deduplicated()).isTrue();
        assertThat(duplicate.reviewId()).isEqualTo(first.reviewId());

        // Force-push synchronize event with newer head_sha fences previous worker
        String delivery2 = "gh-delivery-" + UUID.randomUUID();
        String payload2 = webhookJson(901, "sha-2222");
        String sig2 = hmacVerifier.sign(payload2.getBytes(StandardCharsets.UTF_8), "vexor-l7-secret");

        WebhookIngestionService.WebhookAck forcePushAck = ingestionService.ingest(
                payload2.getBytes(StandardCharsets.UTF_8), delivery2, sig2);
        assertThat(forcePushAck.fencedPreviousWorkers()).isEqualTo(1);

        PrReview oldReview = prReviewRepository.findById(first.reviewId()).orElseThrow();
        assertThat(oldReview.isSuperseded()).isTrue();
        assertThat(oldReview.getSupersededBySha()).isEqualTo("sha-2222");
    }

    private static String webhookJson(int prNumber, String headSha) {
        return """
                {
                  "action": "synchronize",
                  "number": %d,
                  "repository": { "full_name": "vexor-org/payment-gateway" },
                  "pull_request": {
                    "number": %d,
                    "title": "Force push test",
                    "user": { "login": "alex-dev" },
                    "head": { "sha": "%s" },
                    "diff": "diff --git a/src/App.java b/src/App.java\\n--- a/src/App.java\\n+++ b/src/App.java\\n@@ -1,1 +1,2 @@\\n+String x = \\"ok\\";"
                  }
                }
                """.formatted(prNumber, prNumber, headSha);
    }

    private static String zeroVector1536() {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < 1536; i++) {
            if (i > 0) sb.append(',');
            sb.append("0.001");
        }
        sb.append(']');
        return sb.toString();
    }
}
