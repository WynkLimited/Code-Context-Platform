package com.wynk.codecontext.query;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Bounded, authorized mixed-graph walk for neighbors: structural calls, semantic calls,
 * and REST/Kafka/Maven contract import/export edges with team ACL checked at every hop.
 */
@Service
public class MixedGraphTraversal {
    private static final int MAX_PATHS = 100;
    private static final int MAX_EXPAND = 200;
    private final JdbcTemplate jdbc;

    public MixedGraphTraversal(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public enum Direction { OUTBOUND, INBOUND, BOTH }

    public record Edge(String fromSymbol, String toSymbol, String edgeType, String evidence, double confidence,
                       String repository, String commit, UUID generationId, String filePath, Integer line) {}

    public record Path(List<Edge> hops, List<String> symbols) {}

    public record Result(List<Path> paths, String direction, int hops, boolean truncated, boolean depthBoundReached,
                         String completeness, String provenance) {}

    public Result traverse(String team, UUID repositoryId, UUID generationId, String commit, String symbol,
                           Direction direction, int hops) {
        if (team == null || team.isBlank()) throw new SecurityException("authenticated team is required");
        if (symbol == null || symbol.isBlank() || symbol.length() > 512) throw new IllegalArgumentException("invalid symbol query");
        if (hops < 1 || hops > 3) throw new IllegalArgumentException("hops must be between 1 and 3");
        Direction dir = direction == null ? Direction.OUTBOUND : direction;

        var seeds = seedSymbols(generationId, symbol);
        if (seeds.isEmpty()) {
            return new Result(List.of(), dir.name(), hops, false, false, "NO_MATCHES", "MIXED_GRAPH");
        }

        record Pending(String symbol, List<Edge> edges, List<String> symbols) {}
        var queue = new ArrayDeque<Pending>();
        for (String seed : seeds) queue.add(new Pending(seed, List.of(), List.of(seed)));

        var paths = new ArrayList<Path>();
        var seen = new HashSet<String>();
        boolean truncated = false;
        boolean depthBound = false;
        int expansions = 0;

        while (!queue.isEmpty()) {
            if (paths.size() >= MAX_PATHS || expansions >= MAX_EXPAND) {
                truncated = true;
                break;
            }
            var pending = queue.removeFirst();
            if (pending.edges.size() >= hops) {
                depthBound = true;
                continue;
            }
            expansions++;
            List<Edge> next = new ArrayList<>();
            if (dir == Direction.OUTBOUND || dir == Direction.BOTH) {
                next.addAll(outboundEdges(team, repositoryId, generationId, pending.symbol));
            }
            if (dir == Direction.INBOUND || dir == Direction.BOTH) {
                next.addAll(inboundEdges(team, repositoryId, generationId, pending.symbol));
            }
            next.sort((a, b) -> {
                int c = nullSafe(a.edgeType).compareTo(nullSafe(b.edgeType));
                if (c != 0) return c;
                c = nullSafe(a.toSymbol).compareTo(nullSafe(b.toSymbol));
                if (c != 0) return c;
                c = nullSafe(a.fromSymbol).compareTo(nullSafe(b.fromSymbol));
                if (c != 0) return c;
                c = nullSafe(a.repository).compareTo(nullSafe(b.repository));
                if (c != 0) return c;
                return nullSafe(a.filePath).compareTo(nullSafe(b.filePath));
            });
            for (Edge edge : next) {
                String stepTo = switch (dir) {
                    case OUTBOUND -> edge.toSymbol();
                    case INBOUND -> edge.fromSymbol();
                    case BOTH -> pending.symbol.equals(edge.fromSymbol()) ? edge.toSymbol() : edge.fromSymbol();
                };
                if (stepTo == null || stepTo.isBlank()) continue;
                if (pending.symbols.contains(stepTo)) continue;
                String key = String.join("|", pending.symbols) + "|" + edge.edgeType() + "|" + stepTo + "|" + edge.repository();
                if (!seen.add(key)) continue;
                var hopList = new ArrayList<>(pending.edges);
                hopList.add(edge);
                var symbols = new ArrayList<>(pending.symbols);
                symbols.add(stepTo);
                if (paths.size() >= MAX_PATHS) {
                    truncated = true;
                    break;
                }
                paths.add(new Path(List.copyOf(hopList), List.copyOf(symbols)));
                queue.addLast(new Pending(stepTo, List.copyOf(hopList), List.copyOf(symbols)));
            }
        }

        String completeness = paths.isEmpty() ? "NO_MATCHES"
                : truncated || depthBound ? "PARTIAL"
                : "COMPLETE";
        return new Result(List.copyOf(paths), dir.name(), hops, truncated, depthBound, completeness,
                "STRUCTURAL_SEMANTIC_AND_CONTRACT_EDGES");
    }

    private List<String> seedSymbols(UUID generationId, String symbol) {
        String like = "%" + symbol + "%";
        var found = new LinkedHashMap<String, Boolean>();
        for (String sym : jdbc.queryForList("""
                SELECT DISTINCT coalesce(nullif(qualified_name,''), symbol) AS sym
                FROM code_nodes WHERE generation_id=? AND (symbol ILIKE ? OR coalesce(qualified_name,'') ILIKE ?)
                ORDER BY 1 LIMIT 50
                """, String.class, generationId, like, like)) {
            found.putIfAbsent(sym, Boolean.TRUE);
        }
        for (String sym : jdbc.queryForList("""
                SELECT DISTINCT symbol_key FROM semantic_symbols
                WHERE generation_id=? AND symbol_key ILIKE ?
                ORDER BY 1 LIMIT 50
                """, String.class, generationId, like)) {
            found.putIfAbsent(sym, Boolean.TRUE);
        }
        return List.copyOf(found.keySet());
    }

    private List<Edge> outboundEdges(String team, UUID repositoryId, UUID generationId, String from) {
        var edges = new ArrayList<Edge>();
        edges.addAll(jdbc.query("""
                SELECT source.symbol, coalesce(target.symbol,''), e.edge_type, coalesce(e.evidence,''), e.confidence,
                       r.owner||'/'||r.name, g.commit_sha, g.id, source.file_path, source.start_line
                FROM code_edges e
                JOIN code_nodes source ON source.id=e.source_node
                LEFT JOIN code_nodes target ON target.id=e.target_node
                JOIN index_generations g ON g.id=e.generation_id
                JOIN repositories r ON r.id=g.repository_id AND r.enabled AND r.configuration_revision=g.repository_revision
                JOIN team_repository_access a ON a.repository_id=r.id AND a.team=?
                WHERE g.id=? AND g.repository_id=? AND (source.symbol=? OR coalesce(source.qualified_name,'')=?)
                ORDER BY e.edge_type, coalesce(target.symbol,''), source.file_path, source.start_line
                LIMIT 50
                """, (rs, n) -> edge(rs), team, generationId, repositoryId, from, from));
        edges.addAll(jdbc.query("""
                SELECT caller.symbol_key, coalesce(target.symbol_key,''), 'SEMANTIC_'||edge.resolution_status,
                       edge.evidence, edge.confidence, r.owner||'/'||r.name, g.commit_sha, g.id,
                       site.file_path, site.start_line
                FROM semantic_call_edges edge
                JOIN semantic_symbols caller ON caller.id=edge.caller_symbol_id
                LEFT JOIN semantic_symbols target ON target.id=edge.target_symbol_id
                JOIN semantic_call_sites site ON site.id=edge.call_site_id
                JOIN index_generations g ON g.id=edge.generation_id
                JOIN repositories r ON r.id=g.repository_id AND r.enabled AND r.configuration_revision=g.repository_revision
                JOIN team_repository_access a ON a.repository_id=r.id AND a.team=?
                WHERE g.id=? AND g.repository_id=? AND caller.symbol_key=?
                ORDER BY 3, coalesce(target.symbol_key,''), site.file_path, site.start_line
                LIMIT 50
                """, (rs, n) -> edge(rs), team, generationId, repositoryId, from));
        edges.addAll(contractOutbound(team, repositoryId, generationId, from));
        return edges;
    }

    private List<Edge> inboundEdges(String team, UUID repositoryId, UUID generationId, String to) {
        var edges = new ArrayList<Edge>();
        edges.addAll(jdbc.query("""
                SELECT source.symbol, coalesce(target.symbol,''), e.edge_type, coalesce(e.evidence,''), e.confidence,
                       r.owner||'/'||r.name, g.commit_sha, g.id, source.file_path, source.start_line
                FROM code_edges e
                JOIN code_nodes source ON source.id=e.source_node
                JOIN code_nodes target ON target.id=e.target_node
                JOIN index_generations g ON g.id=e.generation_id
                JOIN repositories r ON r.id=g.repository_id AND r.enabled AND r.configuration_revision=g.repository_revision
                JOIN team_repository_access a ON a.repository_id=r.id AND a.team=?
                WHERE g.id=? AND g.repository_id=? AND (target.symbol=? OR coalesce(target.qualified_name,'')=?)
                ORDER BY e.edge_type, source.symbol, source.file_path, source.start_line
                LIMIT 50
                """, (rs, n) -> edge(rs), team, generationId, repositoryId, to, to));
        edges.addAll(jdbc.query("""
                SELECT caller.symbol_key, coalesce(target.symbol_key,''), 'SEMANTIC_'||edge.resolution_status,
                       edge.evidence, edge.confidence, r.owner||'/'||r.name, g.commit_sha, g.id,
                       site.file_path, site.start_line
                FROM semantic_call_edges edge
                JOIN semantic_symbols caller ON caller.id=edge.caller_symbol_id
                JOIN semantic_symbols target ON target.id=edge.target_symbol_id
                JOIN semantic_call_sites site ON site.id=edge.call_site_id
                JOIN index_generations g ON g.id=edge.generation_id
                JOIN repositories r ON r.id=g.repository_id AND r.enabled AND r.configuration_revision=g.repository_revision
                JOIN team_repository_access a ON a.repository_id=r.id AND a.team=?
                WHERE g.id=? AND g.repository_id=? AND target.symbol_key=?
                ORDER BY 3, caller.symbol_key, site.file_path, site.start_line
                LIMIT 50
                """, (rs, n) -> edge(rs), team, generationId, repositoryId, to));
        edges.addAll(contractInbound(team, repositoryId, generationId, to));
        return edges;
    }

    private List<Edge> contractOutbound(String team, UUID repositoryId, UUID generationId, String from) {
        String like = "%" + from + "%";
        return jdbc.query("""
                SELECT DISTINCT coalesce(nullif(p.symbol,''), p.canonical_key),
                       coalesce(nullif(c.symbol,''), c.canonical_key),
                       'CONTRACT_'||c.contract_type||'_EXPORT_TO_IMPORT',
                       coalesce(c.evidence,'CONTRACT_MATCH'), c.confidence,
                       cr.owner||'/'||cr.name, cg.commit_sha, cg.id, c.file_path, c.line
                FROM contracts p
                JOIN index_generations pg ON pg.id=p.generation_id AND pg.id=? AND pg.repository_id=?
                JOIN contracts c ON c.role='IMPORT' AND c.contract_type=p.contract_type AND c.canonical_key=p.canonical_key
                JOIN index_generations cg ON cg.id=c.generation_id AND (cg.published OR cg.snapshot_ready)
                JOIN repositories cr ON cr.id=cg.repository_id AND cr.enabled AND cr.configuration_revision=cg.repository_revision
                JOIN team_repository_access a ON a.repository_id=cr.id AND a.team=?
                WHERE p.role='EXPORT' AND p.contract_type IN ('REST','KAFKA','MAVEN')
                  AND (coalesce(p.symbol,'') ILIKE ? OR p.canonical_key ILIKE ? OR p.file_path ILIKE ?)
                ORDER BY 3, 2, cr.owner, cr.name, c.file_path, c.line
                LIMIT 50
                """, (rs, n) -> edge(rs), generationId, repositoryId, team, like, like, like);
    }

    private List<Edge> contractInbound(String team, UUID repositoryId, UUID generationId, String to) {
        String like = "%" + to + "%";
        return jdbc.query("""
                SELECT DISTINCT coalesce(nullif(c.symbol,''), c.canonical_key),
                       coalesce(nullif(p.symbol,''), p.canonical_key),
                       'CONTRACT_'||p.contract_type||'_IMPORT_FROM_EXPORT',
                       coalesce(p.evidence,'CONTRACT_MATCH'), p.confidence,
                       pr.owner||'/'||pr.name, pg.commit_sha, pg.id, p.file_path, p.line
                FROM contracts c
                JOIN index_generations cg ON cg.id=c.generation_id AND cg.id=? AND cg.repository_id=?
                JOIN contracts p ON p.role='EXPORT' AND p.contract_type=c.contract_type AND p.canonical_key=c.canonical_key
                JOIN index_generations pg ON pg.id=p.generation_id AND (pg.published OR pg.snapshot_ready)
                JOIN repositories pr ON pr.id=pg.repository_id AND pr.enabled AND pr.configuration_revision=pg.repository_revision
                JOIN team_repository_access a ON a.repository_id=pr.id AND a.team=?
                WHERE c.role='IMPORT' AND c.contract_type IN ('REST','KAFKA','MAVEN')
                  AND (coalesce(c.symbol,'') ILIKE ? OR c.canonical_key ILIKE ? OR c.file_path ILIKE ?)
                ORDER BY 3, 2, pr.owner, pr.name, p.file_path, p.line
                LIMIT 50
                """, (rs, n) -> edge(rs), generationId, repositoryId, team, like, like, like);
    }

    private static Edge edge(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Edge(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getDouble(5),
                rs.getString(6), rs.getString(7), rs.getObject(8, UUID.class), rs.getString(9),
                rs.getObject(10) == null ? null : rs.getInt(10));
    }

    private static String nullSafe(String value) {
        return value == null ? "" : value;
    }

    public static Direction parseDirection(String raw) {
        if (raw == null || raw.isBlank()) return Direction.OUTBOUND;
        return Direction.valueOf(raw.strip().toUpperCase(Locale.ROOT));
    }

    public Map<String, Object> toPayload(Result result) {
        var paths = new ArrayList<Map<String, Object>>();
        for (Path path : result.paths()) {
            var hops = new ArrayList<Map<String, Object>>();
            for (Edge edge : path.hops()) {
                var hop = new LinkedHashMap<String, Object>();
                hop.put("from", edge.fromSymbol());
                hop.put("to", edge.toSymbol());
                hop.put("edgeType", edge.edgeType());
                hop.put("evidence", edge.evidence());
                hop.put("confidence", edge.confidence());
                hop.put("repository", edge.repository());
                hop.put("commit", edge.commit());
                hop.put("generation", edge.generationId() == null ? null : edge.generationId().toString());
                hop.put("filePath", edge.filePath());
                hop.put("line", edge.line());
                hops.add(hop);
            }
            var row = new LinkedHashMap<String, Object>();
            row.put("symbols", path.symbols());
            row.put("hops", hops);
            paths.add(row);
        }
        var payload = new LinkedHashMap<String, Object>();
        payload.put("direction", result.direction());
        payload.put("hops", result.hops());
        payload.put("paths", paths);
        payload.put("truncated", result.truncated());
        payload.put("depthBoundReached", result.depthBoundReached());
        payload.put("completeness", result.completeness());
        payload.put("provenance", result.provenance());
        return payload;
    }
}
