package com.vexor.analysis.parser;

public final class GitApplyPatchGenerator {

    private GitApplyPatchGenerator() {}

    /**
     * Generates a valid {@code git apply} compatible unified diff patch for a single-line replacement.
     */
    public static String singleLinePatch(
            String filePath,
            int lineNumber,
            String originalLine,
            String remediatedCode
    ) {
        String cleanPath = filePath.startsWith("b/") ? filePath.substring(2) : filePath;
        String orig = originalLine == null ? "" : originalLine.replace("\r", "");
        String[] replacementLines = (remediatedCode == null ? "" : remediatedCode.replace("\r", ""))
                .split("\n", -1);

        StringBuilder sb = new StringBuilder();
        sb.append("--- a/").append(cleanPath).append('\n');
        sb.append("+++ b/").append(cleanPath).append('\n');
        sb.append("@@ -").append(lineNumber).append(",1 +")
                .append(lineNumber).append(',').append(replacementLines.length).append(" @@\n");
        sb.append('-').append(orig).append('\n');
        for (String r : replacementLines) {
            sb.append('+').append(r).append('\n');
        }
        return sb.toString();
    }
}
