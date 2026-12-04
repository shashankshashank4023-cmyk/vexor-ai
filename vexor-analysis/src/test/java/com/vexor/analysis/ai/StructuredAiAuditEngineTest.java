package com.vexor.analysis.ai;

import com.vexor.analysis.parser.UnifiedDiffAstParser;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class StructuredAiAuditEngineTest {

    private final UnifiedDiffAstParser parser = new UnifiedDiffAstParser();

    @Test
    void triggersCriticLoopUnder085AndRejectsHallucinatedLines() {
        ChatModel chatModel = mock(ChatModel.class);
        AtomicInteger callIndex = new AtomicInteger(0);

        String primaryJson = """
                {
                  "executiveSummary": "Found SSRF and potential SQLi.",
                  "findings": [
                    {
                      "filePath": "src/Client.java",
                      "lineNumber": 5,
                      "severity": "HIGH",
                      "cweId": "CWE-918",
                      "owaspCategory": "A10:2021-SSRF",
                      "confidenceScore": 0.72,
                      "title": "Unvalidated URL fetch (SSRF)",
                      "explanation": "Fetches user-controlled url directly.",
                      "remediatedLine": "httpClient.send(allowlistedUri(url));"
                    },
                    {
                      "filePath": "src/Client.java",
                      "lineNumber": 6,
                      "severity": "MEDIUM",
                      "cweId": "CWE-20",
                      "owaspCategory": "A03:2021-Injection",
                      "confidenceScore": 0.61,
                      "title": "False positive log line",
                      "explanation": "Harmless debug statement.",
                      "remediatedLine": "log.info(safe);"
                    },
                    {
                      "filePath": "src/Client.java",
                      "lineNumber": 999,
                      "severity": "CRITICAL",
                      "cweId": "CWE-89",
                      "owaspCategory": "A03:2021-Injection",
                      "confidenceScore": 0.95,
                      "title": "Hallucinated line number",
                      "explanation": "Does not exist in diff hunk.",
                      "remediatedLine": "// noop"
                    }
                  ]
                }
                """;

        String criticConfirmJson = """
                {
                  "confirmed": true,
                  "revisedConfidence": 0.91,
                  "criticNotes": "Verified unvalidated external URL reaches HTTP sink.",
                  "refinedRemediatedLine": "httpClient.send(AllowlistUriValidator.validate(url));"
                }
                """;

        String criticDismissJson = """
                {
                  "confirmed": false,
                  "revisedConfidence": 0.20,
                  "criticNotes": "Static constant string log statement is not exploitable.",
                  "refinedRemediatedLine": ""
                }
                """;

        when(chatModel.call(any(Prompt.class))).thenAnswer(inv -> {
            int n = callIndex.getAndIncrement();
            String body = switch (n) {
                case 0 -> primaryJson;
                case 1 -> criticConfirmJson;
                default -> criticDismissJson;
            };
            return new ChatResponse(List.of(new Generation(new AssistantMessage(body))));
        });

        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        StructuredAiAuditEngine engine = new StructuredAiAuditEngine(ChatClient.builder(chatModel), meterRegistry);

        String diff = """
                diff --git a/src/Client.java b/src/Client.java
                --- a/src/Client.java
                +++ b/src/Client.java
                @@ -4,1 +4,3 @@ public class Client {
                     void call(String url) {
                +        restTemplate.getForObject(url, String.class);
                +        log.info("completed");
                     }
                """;

        StructuredAiAuditEngine.AiEngineResult result = engine.analyzeWithCriticLoop(
                "Add external fetch",
                parser.parse(diff),
                List.of(),
                List.of()
        );

        // 1 hallucinated line rejected, 1 false positive dismissed by Critic, 1 confirmed by Critic
        assertThat(result.findings()).hasSize(1);
        assertThat(result.findings().get(0).lineNumber()).isEqualTo(5);
        assertThat(result.findings().get(0).criticVerified()).isTrue();
        assertThat(result.findings().get(0).confidenceScore()).isEqualTo(0.91);
        assertThat(result.findings().get(0).unifiedPatch()).contains("AllowlistUriValidator.validate(url)");
        assertThat(meterRegistry.counter("vexor.ai.critic.invocations").count()).isEqualTo(2.0);
        assertThat(meterRegistry.counter("vexor.ai.hallucinations.rejected").count()).isEqualTo(1.0);
    }

    @Test
    void retriesTransientLlmFailureWithExponentialBackoff() {
        ChatModel chatModel = mock(ChatModel.class);
        AtomicInteger calls = new AtomicInteger(0);
        String cleanJson = """
                {
                  "executiveSummary": "Clean change after retry.",
                  "findings": []
                }
                """;
        when(chatModel.call(any(Prompt.class))).thenAnswer(inv -> {
            if (calls.getAndIncrement() < 2) {
                throw new RuntimeException("503 transient gateway timeout");
            }
            return new ChatResponse(List.of(new Generation(new AssistantMessage(cleanJson))));
        });

        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        StructuredAiAuditEngine engine = new StructuredAiAuditEngine(
                ChatClient.builder(chatModel), meterRegistry, 3, 10L
        );

        String diff = """
                diff --git a/src/Ok.java b/src/Ok.java
                --- a/src/Ok.java
                +++ b/src/Ok.java
                @@ -1,1 +1,2 @@
                +int ok = 1;
                """;

        StructuredAiAuditEngine.AiEngineResult result =
                engine.analyzeWithCriticLoop("Safe", parser.parse(diff), List.of(), List.of());

        assertThat(result.executiveSummary()).isEqualTo("Clean change after retry.");
        assertThat(meterRegistry.counter("vexor.ai.retries.total").count()).isEqualTo(2.0);
    }
}
