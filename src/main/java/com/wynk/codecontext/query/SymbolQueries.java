package com.wynk.codecontext.query;

import com.wynk.codecontext.index.ScipSymbolRoles;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Shared symbol and SCIP evidence lookups used by MCP tools. */
@Service
public class SymbolQueries {
    private final JdbcTemplate jdbc;

    public SymbolQueries(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Map<String, Object>> symbolRows(String team, String symbol, String repository, UUID generation) {
        if (symbol == null || symbol.isBlank() || symbol.length() > 512) {
            throw new IllegalArgumentException("invalid symbol query");
        }
        String like = "%" + symbol + "%";
        var args = new java.util.ArrayList<Object>();
        args.add(team);
        args.add(like);
        args.add(like);
        String sql = """
SELECT r.owner||'/'||r.name AS repository,g.commit_sha AS commit,n.node_type,n.symbol,n.qualified_name,n.file_path,n.start_line,n.end_line,
       coalesce(n.metadata->>'provenance','PARSER') AS provenance
          FROM code_nodes n JOIN index_generations g ON g.id=n.generation_id
          JOIN repositories r ON r.id=g.repository_id JOIN team_repository_access a ON a.repository_id=r.id AND a.team=?
          WHERE r.enabled AND (n.symbol ILIKE ? OR coalesce(n.qualified_name,'') ILIKE ?)""";
        if (repository != null && !repository.isBlank()) {
            sql += " AND r.owner||'/'||r.name=?";
            args.add(repository);
        }
        if (generation == null) sql += " AND g.published";
        else {
            sql += " AND g.id=?";
            args.add(generation);
        }
        sql += " ORDER BY 1,n.file_path,n.start_line,n.end_line,n.symbol,n.qualified_name,n.id LIMIT 101";
        return jdbc.queryForList(sql, args.toArray());
    }

    public Map<String, Object> scipEvidence(UUID generation, String symbol, boolean definitions) {
        var digest = jdbc.queryForObject("SELECT scip_fingerprint FROM index_generations WHERE id=?", String.class, generation);
        if (digest == null) {
            return Map.of("status", "SCIP_UNAVAILABLE", "occurrences", List.of(), "relationships", List.of());
        }
        var occurrences = jdbc.queryForList("""
            SELECT s.symbol_key,o.file_path,o.start_line,o.start_column,o.end_line,o.end_column,o.position_encoding,o.roles,
                   'EXACT' AS provenance
            FROM symbol_occurrences o JOIN semantic_symbols s ON s.id=o.symbol_id AND s.generation_id=o.generation_id
            WHERE o.generation_id=? AND (s.symbol_key=? OR s.declaring_type=?)
              AND (NOT ? OR (o.roles & 1)=1)
            ORDER BY o.file_path,o.start_line,o.start_column,s.symbol_key,o.end_line,o.end_column,o.roles LIMIT 101
            """, generation, symbol, symbol, definitions);
        occurrences.forEach(row -> row.put("roleNames",
                ScipSymbolRoles.decodeRoles(((Number) row.get("roles")).intValue())));
        List<Map<String, Object>> relationships = definitions ? List.of() : jdbc.queryForList("""
            SELECT src.symbol_key AS source,dst.symbol_key AS target,
                   e.reference_link,e.implementation_link,e.type_definition_link,e.definition_link
            FROM semantic_symbol_relationships e
            JOIN semantic_symbols src ON src.id=e.source_symbol AND src.generation_id=e.generation_id
            JOIN semantic_symbols dst ON dst.id=e.target_symbol AND dst.generation_id=e.generation_id
            WHERE e.generation_id=? AND (src.symbol_key=? OR src.declaring_type=? OR dst.symbol_key=? OR dst.declaring_type=?)
            ORDER BY 1,2,3,4,5,6 LIMIT 101
            """, generation, symbol, symbol, symbol, symbol);
        return Map.of("status", "AVAILABLE_FOR_INDEXED_DOCUMENTS", "source", "SCIP", "artifactSha256", digest,
                "occurrences", occurrences.subList(0, Math.min(100, occurrences.size())),
                "relationships", relationships.subList(0, Math.min(100, relationships.size())),
                "truncated", occurrences.size() > 100 || relationships.size() > 100);
    }

    /**
     * Resolve a symbol to its definition file span at a generation for history/blame.
     * Prefers SCIP definition occurrences, then exact parser {@code code_nodes}.
     */
    public Optional<DefinitionLocation> definitionAt(UUID generation, String symbol) {
        if (symbol == null || symbol.isBlank() || symbol.length() > 512) {
            throw new IllegalArgumentException("invalid symbol query");
        }
        var scip = jdbc.queryForList("""
            SELECT s.symbol_key AS symbol,o.file_path,o.start_line,o.end_line,'SCIP' AS evidence_source
            FROM symbol_occurrences o
            JOIN semantic_symbols s ON s.id=o.symbol_id AND s.generation_id=o.generation_id
            WHERE o.generation_id=? AND (s.symbol_key=? OR s.declaring_type=?)
              AND (o.roles & 1)=1
            ORDER BY o.file_path,o.start_line,s.symbol_key
            LIMIT 2
            """, generation, symbol, symbol);
        if (scip.size() == 1) {
            var row = scip.getFirst();
            return Optional.of(new DefinitionLocation(
                    (String) row.get("symbol"),
                    (String) row.get("file_path"),
                    ((Number) row.get("start_line")).intValue(),
                    row.get("end_line") == null ? ((Number) row.get("start_line")).intValue() : ((Number) row.get("end_line")).intValue(),
                    "SCIP"));
        }
        if (scip.size() > 1) return Optional.empty();
        var nodes = jdbc.queryForList("""
            SELECT n.symbol,n.file_path,n.start_line,n.end_line,'PARSER' AS evidence_source
            FROM code_nodes n
            WHERE n.generation_id=? AND (n.symbol=? OR coalesce(n.qualified_name,'')=?)
            ORDER BY n.file_path,n.start_line,n.id
            LIMIT 2
            """, generation, symbol, symbol);
        if (nodes.size() != 1) return Optional.empty();
        var row = nodes.getFirst();
        return Optional.of(new DefinitionLocation(
                (String) row.get("symbol"),
                (String) row.get("file_path"),
                ((Number) row.get("start_line")).intValue(),
                ((Number) row.get("end_line")).intValue(),
                "PARSER"));
    }

    public record DefinitionLocation(String symbol, String path, int startLine, int endLine, String evidenceSource) {}

    /**
     * Resolve the enclosing method/class at a path and 1-based line for RCA stack frames.
     * Prefers SCIP definition occurrences, then parser {@code code_nodes}.
     */
    public List<Map<String, Object>> enclosingAt(String team, UUID generation, String path, int line) {
        if (path == null || path.isBlank() || path.length() > 4096 || line < 1) {
            throw new IllegalArgumentException("path and positive line are required");
        }
        var scip = jdbc.queryForList("""
            SELECT s.symbol_key AS symbol,s.declaring_type,s.signature,s.symbol_kind,o.file_path,o.start_line,o.end_line,
                   'EXACT' AS provenance,'SCIP' AS evidence_source
            FROM symbol_occurrences o
            JOIN semantic_symbols s ON s.id=o.symbol_id AND s.generation_id=o.generation_id
            JOIN index_generations g ON g.id=o.generation_id
            JOIN repositories r ON r.id=g.repository_id
            JOIN team_repository_access a ON a.repository_id=r.id AND a.team=?
            WHERE o.generation_id=? AND o.file_path=? AND (o.roles & 1)=1
              AND o.start_line<=? AND (o.end_line IS NULL OR o.end_line>=?)
            ORDER BY (o.end_line - o.start_line) ASC NULLS LAST, o.start_line DESC, s.symbol_key
            LIMIT 5
            """, team, generation, path, line, line);
        if (!scip.isEmpty()) return scip;
        return jdbc.queryForList("""
            SELECT n.symbol,n.qualified_name AS declaring_type,n.node_type AS symbol_kind,n.file_path,n.start_line,n.end_line,
                   'HEURISTIC' AS provenance,'PARSER' AS evidence_source, CAST(NULL AS text) AS signature
            FROM code_nodes n
            JOIN index_generations g ON g.id=n.generation_id
            JOIN repositories r ON r.id=g.repository_id
            JOIN team_repository_access a ON a.repository_id=r.id AND a.team=?
            WHERE n.generation_id=? AND n.file_path=? AND n.start_line<=? AND n.end_line>=?
              AND n.node_type IN ('METHOD','CONSTRUCTOR','FUNCTION','CLASS','INTERFACE','ENUM')
            ORDER BY (n.end_line - n.start_line) ASC, n.start_line DESC, n.symbol, n.id
            LIMIT 5
            """, team, generation, path, line, line);
    }
}
