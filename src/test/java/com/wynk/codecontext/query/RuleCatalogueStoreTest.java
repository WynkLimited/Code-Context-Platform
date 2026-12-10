package com.wynk.codecontext.query;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RuleCatalogueStoreTest {
    @Test
    void reportsInsufficientPrecisionAndPathHints() {
        var active = row("null-checks", "ACTIVE", "src/AGENTS.md", 5, 4, 1);
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString(), eq("null-checks"))).thenReturn(List.of(active));
        when(jdbc.queryForList(anyString(), eq("platform"))).thenReturn(List.of(active));

        var store = new RuleCatalogueStore(jdbc);
        var found = store.lookup("null-checks");
        assertEquals("FOUND", found.get("status"));
        @SuppressWarnings("unchecked")
        var rule = (Map<String, Object>) found.get("rule");
        assertEquals("INSUFFICIENT_SAMPLES", rule.get("precisionEvidence"));
        assertEquals(0.8d, (Double) rule.get("precision"), 1e-9);

        var hints = store.hintsForPaths("platform",List.of("src/main/App.java"));
        assertEquals(1, hints.size());
        assertEquals("null-checks", hints.getFirst().get("ruleKey"));
        assertTrue(store.hintsForPaths("platform",List.of("other/App.java")).isEmpty());
    }

    private static Map<String, Object> row(String key, String status, String source, int samples, int tp, int fp) {
        var row = new LinkedHashMap<String, Object>();
        row.put("rule_key", key);
        row.put("owner", "platform");
        row.put("version", "1.0.0");
        row.put("title", key);
        row.put("status", status);
        row.put("source_path", source);
        row.put("precision_samples", samples);
        row.put("precision_true_positives", tp);
        row.put("precision_false_positives", fp);
        row.put("updated_at", Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")));
        return row;
    }
}
