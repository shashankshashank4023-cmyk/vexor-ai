package com.vexor.analysis.scanner;

import com.vexor.analysis.model.CandidateFinding;
import com.vexor.analysis.parser.UnifiedDiffAstParser;
import com.vexor.domain.model.FindingSeverity;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ShannonEntropySecretScannerTest {

    private final UnifiedDiffAstParser parser = new UnifiedDiffAstParser();
    private final ShannonEntropySecretScanner scanner = new ShannonEntropySecretScanner();

    @Test
    void detectsHighEntropySecretAndGeneratesValidGitApplyPatch() {
        String diff = """
                diff --git a/src/Config.java b/src/Config.java
                --- a/src/Config.java
                +++ b/src/Config.java
                @@ -4,2 +4,4 @@ public class Config {
                     void init() {
                +        String signingSecret = "9XkP2mQ8vL4rT7wZ1nB6cF3jH5yD0gA8";
                +        String lowEntropy = "aaaaaaaaaaaaaaaaaaaa";
                     }
                """;

        List<CandidateFinding> findings = scanner.scan(parser.parse(diff));

        assertThat(findings).hasSize(1);
        CandidateFinding hit = findings.get(0);
        assertThat(hit.severity()).isEqualTo(FindingSeverity.HIGH);
        assertThat(hit.lineNumber()).isEqualTo(5);
        assertThat(hit.unifiedPatch()).contains("--- a/src/Config.java");
        assertThat(hit.unifiedPatch()).contains("+++ b/src/Config.java");
        assertThat(hit.unifiedPatch()).contains("@@ -5,1 +5,1 @@");
    }

    @Test
    void computesExpectedShannonEntropy() {
        assertThat(ShannonEntropySecretScanner.shannonEntropy("aaaaaaaaaa")).isZero();
        assertThat(ShannonEntropySecretScanner.shannonEntropy("9XkP2mQ8vL4rT7wZ1nB6cF3jH5yD0gA8"))
                .isGreaterThan(4.2);
    }
}
