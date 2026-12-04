package com.vexor.analysis.parser;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Unified Git Diff Parser that:
 * 1. Filters out low-risk files (lockfiles, markdown, static assets) prior to LLM invocation.
 * 2. Maps every added ({@code +}) line to its exact target-file line number and enclosing class/method AST context.
 * 3. Tracks valid added hunk line boundaries to detect and reject hallucinated LLM line numbers.
 */
@Component
public class UnifiedDiffAstParser {

    private static final Pattern DIFF_GIT_HEADER = Pattern.compile("^diff --git a/.+? b/(.+)$");
    private static final Pattern PLUS_FILE_HEADER = Pattern.compile("^\\+\\+\\+ (?:b/)?(.+)$");
    private static final Pattern HUNK_HEADER = Pattern.compile("^@@ -(\\d+)(?:,(\\d+))? \\+(\\d+)(?:,(\\d+))? @@(.*)$");

    private static final Pattern CLASS_PATTERN = Pattern.compile(
            "(?:public|private|protected|export|abstract|final|static|\\s)*\\b(?:class|interface|record|enum)\\s+([A-Za-z_][A-Za-z0-9_]*)"
    );
    private static final Pattern METHOD_PATTERN = Pattern.compile(
            "(?:public|private|protected|static|final|synchronized|async|export|function|def|func)\\s+(?:[\\w<>\\[\\],?\\s]+\\s+)?([A-Za-z_][A-Za-z0-9_]*)\\s*\\([^;]*\\)"
    );

    private static final Set<String> IGNORED_BASENAMES = Set.of(
            "package-lock.json",
            "yarn.lock",
            "pnpm-lock.yaml",
            "cargo.lock",
            "go.sum",
            "poetry.lock",
            "composer.lock"
    );

    private static final List<String> IGNORED_EXTENSIONS = List.of(
            ".md", ".markdown", ".txt", ".png", ".jpg", ".jpeg", ".gif", ".svg", ".ico", ".woff", ".woff2"
    );

    public record AddedLine(
            String filePath,
            int lineNumber,
            String content,
            String enclosingSymbol
    ) {}

    public record LineRange(int startLine, int endLine) {
        public boolean contains(int line) {
            return line >= startLine && line <= endLine;
        }
    }

    public record ParsedDiff(
            List<AddedLine> addedLines,
            Map<String, List<LineRange>> validHunkRanges,
            List<String> skippedLowRiskFiles
    ) {
        public boolean isLineWithinParsedHunk(String filePath, int lineNumber) {
            List<LineRange> ranges = validHunkRanges.get(filePath);
            if (ranges == null) return false;
            return ranges.stream().anyMatch(r -> r.contains(lineNumber));
        }

        public String findLineContent(String filePath, int lineNumber) {
            return addedLines.stream()
                    .filter(l -> l.filePath().equals(filePath) && l.lineNumber() == lineNumber)
                    .map(AddedLine::content)
                    .findFirst()
                    .orElse("");
        }

        public String toPromptView() {
            StringBuilder sb = new StringBuilder();
            String lastFile = null;
            for (AddedLine line : addedLines) {
                if (!line.filePath().equals(lastFile)) {
                    sb.append("\n=== FILE: ").append(line.filePath()).append(" ===\n");
                    lastFile = line.filePath();
                }
                sb.append("L").append(line.lineNumber())
                        .append(" [").append(line.enclosingSymbol()).append("]: ")
                        .append(line.content()).append('\n');
            }
            return sb.toString();
        }
    }

    public ParsedDiff parse(String rawDiff) {
        if (rawDiff == null || rawDiff.isBlank()) {
            return new ParsedDiff(List.of(), Map.of(), List.of());
        }

        String[] lines = rawDiff.replace("\r\n", "\n").split("\n", -1);
        List<AddedLine> addedLines = new ArrayList<>();
        Map<String, List<LineRange>> ranges = new LinkedHashMap<>();
        List<String> skippedFiles = new ArrayList<>();

        String currentFile = null;
        boolean skipCurrentFile = false;
        boolean inHunk = false;
        boolean hasDiffMarkers = false;
        int currentNewLine = 0;
        int hunkStartLine = 0;
        int hunkEndLine = 0;

        String currentClass = "GlobalScope";
        String currentMethod = "module";

        for (String line : lines) {
            Matcher gitMatcher = DIFF_GIT_HEADER.matcher(line);
            if (gitMatcher.matches()) {
                hasDiffMarkers = true;
                closeHunkRange(ranges, currentFile, skipCurrentFile, inHunk, hunkStartLine, hunkEndLine);
                inHunk = false;
                currentFile = gitMatcher.group(1).trim();
                skipCurrentFile = isLowRiskFile(currentFile);
                if (skipCurrentFile) skippedFiles.add(currentFile);
                currentClass = inferClassFromFilename(currentFile);
                currentMethod = "module";
                continue;
            }

            if (line.startsWith("--- ")) {
                hasDiffMarkers = true;
                continue;
            }

            Matcher plusMatcher = PLUS_FILE_HEADER.matcher(line);
            if (plusMatcher.matches()) {
                hasDiffMarkers = true;
                String target = plusMatcher.group(1).trim();
                if ("/dev/null".equals(target)) {
                    skipCurrentFile = true;
                } else {
                    currentFile = target;
                    skipCurrentFile = isLowRiskFile(currentFile);
                    currentClass = inferClassFromFilename(currentFile);
                }
                continue;
            }

            Matcher hunkMatcher = HUNK_HEADER.matcher(line);
            if (hunkMatcher.matches()) {
                hasDiffMarkers = true;
                closeHunkRange(ranges, currentFile, skipCurrentFile, inHunk, hunkStartLine, hunkEndLine);
                if (currentFile == null) {
                    currentFile = "sandbox/Snippet.java";
                    currentClass = "Snippet";
                }
                currentNewLine = Integer.parseInt(hunkMatcher.group(3));
                hunkStartLine = currentNewLine;
                hunkEndLine = currentNewLine - 1;
                inHunk = true;

                String hunkContext = hunkMatcher.group(5) != null ? hunkMatcher.group(5).trim() : "";
                String extracted = extractSymbol(hunkContext, currentClass);
                if (extracted != null) {
                    currentMethod = extracted;
                }
                continue;
            }

            if (!inHunk || skipCurrentFile) {
                continue;
            }

            if (line.startsWith("+")) {
                String code = line.substring(1);
                String maybeClass = extractClass(code);
                if (maybeClass != null) currentClass = maybeClass;
                String maybeMethod = extractMethod(code);
                if (maybeMethod != null) currentMethod = maybeMethod;

                String enclosing = currentClass + "#" + currentMethod;
                addedLines.add(new AddedLine(currentFile, currentNewLine, code, enclosing));
                hunkEndLine = currentNewLine;
                currentNewLine++;
            } else if (line.startsWith("-") || line.startsWith("\\")) {
                // Deleted lines and no-newline markers do not increment target line numbers.
            } else {
                String context = line.startsWith(" ") ? line.substring(1) : line;
                String maybeClass = extractClass(context);
                if (maybeClass != null) currentClass = maybeClass;
                String maybeMethod = extractMethod(context);
                if (maybeMethod != null) currentMethod = maybeMethod;

                hunkEndLine = currentNewLine;
                currentNewLine++;
            }
        }

        closeHunkRange(ranges, currentFile, skipCurrentFile, inHunk, hunkStartLine, hunkEndLine);

        if (!hasDiffMarkers && addedLines.isEmpty()) {
            String fallbackFile = "sandbox/Snippet.java";
            String cls = "Snippet";
            String method = "snippet";
            for (int i = 0; i < lines.length; i++) {
                String code = lines[i];
                String maybeClass = extractClass(code);
                if (maybeClass != null) cls = maybeClass;
                String maybeMethod = extractMethod(code);
                if (maybeMethod != null) method = maybeMethod;
                addedLines.add(new AddedLine(fallbackFile, i + 1, code, cls + "#" + method));
            }
            if (lines.length > 0) {
                ranges.put(fallbackFile, List.of(new LineRange(1, lines.length)));
            }
        }

        return new ParsedDiff(List.copyOf(addedLines), Map.copyOf(ranges), List.copyOf(skippedFiles));
    }

    public static boolean isLowRiskFile(String filePath) {
        if (filePath == null) return false;
        String lower = filePath.toLowerCase();
        String baseName = lower.contains("/") ? lower.substring(lower.lastIndexOf('/') + 1) : lower;
        if (IGNORED_BASENAMES.contains(baseName)) {
            return true;
        }
        return IGNORED_EXTENSIONS.stream().anyMatch(lower::endsWith);
    }

    private static void closeHunkRange(
            Map<String, List<LineRange>> ranges,
            String file,
            boolean skip,
            boolean inHunk,
            int start,
            int end
    ) {
        if (!inHunk || skip || file == null || end < start) return;
        ranges.computeIfAbsent(file, k -> new ArrayList<>()).add(new LineRange(start, end));
    }

    private static String inferClassFromFilename(String path) {
        String name = path.contains("/") ? path.substring(path.lastIndexOf('/') + 1) : path;
        int dot = name.indexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String extractClass(String line) {
        Matcher m = CLASS_PATTERN.matcher(line);
        return m.find() ? m.group(1) : null;
    }

    private static String extractMethod(String line) {
        Matcher m = METHOD_PATTERN.matcher(line);
        if (m.find()) {
            String candidate = m.group(1);
            if (!Set.of("if", "for", "while", "switch", "catch", "return").contains(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private static String extractSymbol(String hunkContext, String fallbackClass) {
        if (hunkContext == null || hunkContext.isBlank()) return null;
        String method = extractMethod(hunkContext);
        if (method != null) return method;
        String cls = extractClass(hunkContext);
        return cls != null ? cls : fallbackClass;
    }
}
