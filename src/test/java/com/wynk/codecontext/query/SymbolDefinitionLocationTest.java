package com.wynk.codecontext.query;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SymbolDefinitionLocationTest {
    @Test
    void prefersUniqueScipDefinitionAndRejectsAmbiguousParserMatches() {
        var jdbc = mock(JdbcTemplate.class);
        var generation = UUID.randomUUID();
        when(jdbc.queryForList(anyString(), eq(generation), eq("Money"), eq("Money")))
                .thenReturn(List.of(Map.of(
                        "symbol", "Money",
                        "file_path", "src/Money.java",
                        "start_line", 10,
                        "end_line", 40,
                        "evidence_source", "SCIP")));
        when(jdbc.queryForList(anyString(), eq(generation), eq("Ambiguous"), eq("Ambiguous")))
                .thenAnswer(invocation -> {
                    String sql = invocation.getArgument(0);
                    if (sql.contains("symbol_occurrences")) return List.of();
                    return List.of(
                            Map.of("symbol", "Ambiguous", "file_path", "a.java", "start_line", 1, "end_line", 2, "evidence_source", "PARSER"),
                            Map.of("symbol", "Ambiguous", "file_path", "b.java", "start_line", 1, "end_line", 2, "evidence_source", "PARSER"));
                });

        var queries = new SymbolQueries(jdbc);
        var location = queries.definitionAt(generation, "Money").orElseThrow();
        assertEquals("src/Money.java", location.path());
        assertEquals(10, location.startLine());
        assertEquals(40, location.endLine());
        assertEquals("SCIP", location.evidenceSource());
        assertTrue(queries.definitionAt(generation, "Ambiguous").isEmpty());
    }
}
