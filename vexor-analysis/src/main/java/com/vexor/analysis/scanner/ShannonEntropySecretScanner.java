package com.vexor.analysis.scanner;

import com.vexor.analysis.model.CandidateFinding;
import com.vexor.analysis.parser.GitApplyPatchGenerator;
import com.vexor.analysis.parser.UnifiedDiffAstParser;
import com.vexor.domain.model.FindingSeverity;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic fast-path secret scanner combining regex rules with Shannon entropy analysis.
 */
@Component
public class ShannonEntropySecretScanner {

    private static final double ENTROPY_THRESHOLD_BITS = 3.85;
    private static final int MIN_ENTROPY_TOKEN_LENGTH = 20;

    private static final Pattern QUOTED_LITERAL = Pattern.compile("[\"']([A-Za-z0-9+/=_-]{20,})[\"']");
    private static final Pattern SECRET_CONTEXT = Pattern.compile(
            "(?i)(secret|token|key|password|passwd|credential|auth|bearer|private)"
    );

    private record Rule(
            String id,
            FindingSeverity severity,
            String cweId,
            String owasp,
            Pattern pattern,
            String title,
            String explanation,
            String replacement
    ) {}

    private static final List<Rule> RULES = List.of(
            new Rule(
                    "AWS_ACCESS_KEY",
                    FindingSeverity.CRITICAL,
                    "CWE-798",
                    "A07:2021-Identification and Authentication Failures",
                    Pattern.compile("\\b(A3T[A-Z0-9]|AKIA|AGPA|AIDA|AROA|AIPA|ANPA|ANVA|ASIA)[A-Z0-9]{16}\\b"),
                    "Hardcoded AWS Access Key ID",
                    "Static AWS IAM access key literal embedded in source code.",
                    "String awsKey = System.getenv(\"AWS_ACCESS_KEY_ID\");"
            ),
            new Rule(
                    "PRIVATE_KEY_HEADER",
                    FindingSeverity.CRITICAL,
                    "CWE-321",
                    "A02:2021-Cryptographic Failures",
                    Pattern.compile("-----BEGIN (?:RSA |EC |DSA |OPENSSH |PGP )?PRIVATE KEY-----"),
                    "Embedded Cryptographic Private Key",
                    "Private key PEM block committed directly in source code.",
                    "// Private key removed: inject via KMS or Secrets Manager"
            ),
            new Rule(
                    "GITHUB_TOKEN",
                    FindingSeverity.CRITICAL,
                    "CWE-798",
                    "A07:2021-Identification and Authentication Failures",
                    Pattern.compile("\\bgh[pousr]_[A-Za-z0-9_]{36,255}\\b"),
                    "Hardcoded GitHub Access Token",
                    "GitHub personal/OAuth access token detected in diff.",
                    "String githubToken = System.getenv(\"GITHUB_TOKEN\");"
            ),
            new Rule(
                    "SQL_CONCATENATION",
                    FindingSeverity.HIGH,
                    "CWE-89",
                    "A03:2021-Injection",
                    Pattern.compile("(?i)(?:SELECT|INSERT|UPDATE|DELETE)\\s+.{0,80}[\"']\\s*\\+\\s*[A-Za-z_][A-Za-z0-9_.]*"),
                    "SQL Injection via String Concatenation",
                    "Dynamic SQL built via string concatenation enables arbitrary SQL injection.",
                    "// Use parameterized PreparedStatement / JdbcTemplate bind arguments instead of concatenation"
            )
    );

    public List<CandidateFinding> scan(UnifiedDiffAstParser.ParsedDiff diff) {
        List<CandidateFinding> findings = new ArrayList<>();

        for (UnifiedDiffAstParser.AddedLine line : diff.addedLines()) {
            String content = line.content();
            boolean matchedRule = false;

            for (Rule rule : RULES) {
                if (rule.pattern().matcher(content).find()) {
                    findings.add(new CandidateFinding(
                            line.filePath(),
                            line.enclosingSymbol(),
                            line.lineNumber(),
                            rule.severity(),
                            rule.cweId(),
                            rule.owasp(),
                            0.99,
                            true,
                            "Deterministic fast-path regex signature: " + rule.id(),
                            rule.title(),
                            rule.explanation(),
                            GitApplyPatchGenerator.singleLinePatch(
                                    line.filePath(), line.lineNumber(), content, rule.replacement()
                            )
                    ));
                    matchedRule = true;
                    break;
                }
            }

            if (!matchedRule && SECRET_CONTEXT.matcher(content).find()) {
                Matcher literalMatcher = QUOTED_LITERAL.matcher(content);
                while (literalMatcher.find()) {
                    String candidate = literalMatcher.group(1);
                    double entropy = shannonEntropy(candidate);
                    if (candidate.length() >= MIN_ENTROPY_TOKEN_LENGTH && entropy >= ENTROPY_THRESHOLD_BITS) {
                        findings.add(new CandidateFinding(
                                line.filePath(),
                                line.enclosingSymbol(),
                                line.lineNumber(),
                                FindingSeverity.HIGH,
                                "CWE-798",
                                "A07:2021-Identification and Authentication Failures",
                                0.92,
                                true,
                                "Shannon entropy %.2f bits/char exceeded threshold %.2f".formatted(entropy, ENTROPY_THRESHOLD_BITS),
                                "High-Entropy Hardcoded Secret",
                                "Detected high-entropy secret literal (H=%.2f bits/char) inside credential assignment."
                                        .formatted(entropy),
                                GitApplyPatchGenerator.singleLinePatch(
                                        line.filePath(),
                                        line.lineNumber(),
                                        content,
                                        "// Externalize high-entropy secret to environment/vault"
                                )
                        ));
                        break;
                    }
                }
            }
        }

        return List.copyOf(findings);
    }

    public static double shannonEntropy(String input) {
        if (input == null || input.isEmpty()) {
            return 0.0;
        }
        Map<Character, Integer> counts = new HashMap<>();
        for (int i = 0; i < input.length(); i++) {
            counts.merge(input.charAt(i), 1, Integer::sum);
        }
        double entropy = 0.0;
        double len = input.length();
        for (int count : counts.values()) {
            double p = count / len;
            entropy -= p * (Math.log(p) / Math.log(2.0));
        }
        return entropy;
    }
}
