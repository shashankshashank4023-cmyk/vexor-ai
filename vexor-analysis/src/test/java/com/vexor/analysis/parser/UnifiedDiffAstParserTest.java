package com.vexor.analysis.parser;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UnifiedDiffAstParserTest {

    private final UnifiedDiffAstParser parser = new UnifiedDiffAstParser();

    @Test
    void mapsEnclosingAstContextAndSkipsLockfilesAndMarkdown() {
        String diff = """
                diff --git a/package-lock.json b/package-lock.json
                --- a/package-lock.json
                +++ b/package-lock.json
                @@ -1,1 +1,2 @@
                +"foo": "bar"
                diff --git a/README.md b/README.md
                --- a/README.md
                +++ b/README.md
                @@ -1,1 +1,2 @@
                +# Docs
                diff --git a/src/main/java/com/acme/OrderDao.java b/src/main/java/com/acme/OrderDao.java
                --- a/src/main/java/com/acme/OrderDao.java
                +++ b/src/main/java/com/acme/OrderDao.java
                @@ -20,4 +20,5 @@ public class OrderDao {
                     public Order findOrder(String id) {
                -        String oldSql = "SELECT * FROM orders WHERE id = ?";
                +        String sql = "SELECT * FROM orders WHERE id = '" + id + "'";
                         return jdbc.queryForObject(sql, Order.class);
                     }
                """;

        UnifiedDiffAstParser.ParsedDiff parsed = parser.parse(diff);

        assertThat(parsed.skippedLowRiskFiles()).containsExactly("package-lock.json", "README.md");
        assertThat(parsed.addedLines()).hasSize(1);
        UnifiedDiffAstParser.AddedLine line = parsed.addedLines().get(0);
        assertThat(line.filePath()).isEqualTo("src/main/java/com/acme/OrderDao.java");
        assertThat(line.lineNumber()).isEqualTo(21);
        assertThat(line.enclosingSymbol()).isEqualTo("OrderDao#findOrder");
        assertThat(parsed.isLineWithinParsedHunk("src/main/java/com/acme/OrderDao.java", 21)).isTrue();
        assertThat(parsed.isLineWithinParsedHunk("src/main/java/com/acme/OrderDao.java", 99)).isFalse();
    }
}
