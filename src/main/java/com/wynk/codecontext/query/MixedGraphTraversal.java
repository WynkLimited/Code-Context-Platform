package com.wynk.codecontext.query;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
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
    private static final long EXPANSION_BUDGET_NS = java.time.Duration.ofMillis(200).toNanos();
    private final JdbcTemplate jdbc;

    public MixedGraphTraversal(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public enum Direction { OUTBOUND, INBOUND, BOTH }

    public record Edge(String fromSymbol, String toSymbol, String edgeType, String evidence, double confidence,
                       String repository, String commit, UUID generationId, String filePath, Integer line, UUID repositoryId) {}

    public record Path(List<Edge> hops, List<String> symbols) {}

    public record Result(List<Path> paths, String direction, int hops, boolean truncated, boolean depthBoundReached,
                         String completeness, String provenance) {}

    public Result traverse(String team, UUID repositoryId, UUID generationId, String commit, String symbol,
                           Direction direction, int hops) {
        if (team == null || team.isBlank()) throw new SecurityException("authenticated team is required");
        if (symbol == null || symbol.isBlank() || symbol.length() > 512) throw new IllegalArgumentException("invalid symbol query");
        if (hops < 1 || hops > 3) throw new IllegalArgumentException("hops must be between 1 and 3");
        Direction dir = direction == null ? Direction.OUTBOUND : direction;

        long deadline=System.nanoTime()+EXPANSION_BUDGET_NS;
        var seeds = seedSymbols(team, repositoryId, generationId, commit, symbol);
        record Vertex(UUID repository, UUID generation, String symbol) {}
        record Pending(List<Vertex> vertices, List<Edge> edges) {}
        var queue = new ArrayDeque<Pending>();
        boolean truncated = seeds.size() > MAX_PATHS;
        for (String seed : seeds.stream().limit(MAX_PATHS).toList()) {
            queue.add(new Pending(List.of(new Vertex(repositoryId, generationId, seed)), List.of()));
        }

        var paths = new ArrayList<Path>();
        boolean depthBound = false;
        int expansions = 0;
        while (!queue.isEmpty()) {
            if (++expansions > MAX_EXPAND || System.nanoTime()-deadline>=0) {
                truncated = true;
                break;
            }
            var pending = queue.removeFirst();
            var current = pending.vertices().getLast();
            var adjacent = new LinkedHashSet<Edge>();
            if (dir != Direction.INBOUND) {
                adjacent.addAll(outboundEdges(team, current.repository(), current.generation(), current.symbol()));
            }
            if (dir != Direction.OUTBOUND) {
                adjacent.addAll(inboundEdges(team, current.repository(), current.generation(), current.symbol()));
            }
            var ordered = adjacent.stream().sorted(Comparator.comparing(Edge::edgeType)
                    .thenComparing(Edge::toSymbol).thenComparing(Edge::fromSymbol)
                    .thenComparing(Edge::repository).thenComparing(Edge::generationId)
                    .thenComparing(Edge::filePath).thenComparing(Edge::line, Comparator.nullsLast(Integer::compareTo))
                    .thenComparing(Edge::evidence).thenComparingDouble(Edge::confidence)).toList();
            for (Edge edge : ordered) {
                String other = dir == Direction.INBOUND || (dir == Direction.BOTH
                        && !current.symbol().equals(edge.fromSymbol())) ? edge.fromSymbol() : edge.toSymbol();
                if (other.isBlank()) continue;
                var next = new Vertex(edge.repositoryId(), edge.generationId(), other);
                if (pending.vertices().contains(next)) continue;
                if (paths.size() == MAX_PATHS) {
                    truncated = true;
                    break;
                }
                var vertices = new ArrayList<>(pending.vertices());
                vertices.add(next);
                var chain = new ArrayList<>(pending.edges());
                chain.add(edge);
                paths.add(new Path(List.copyOf(chain), vertices.stream().map(Vertex::symbol).toList()));
                if (chain.size() < hops) queue.addLast(new Pending(vertices, chain));
                else depthBound = true;
            }
            if (truncated && paths.size() == MAX_PATHS) break;
        }
        String completeness = truncated ? "PARTIAL" : paths.isEmpty() ? "NO_MATCHES" : "COMPLETE";
        return new Result(List.copyOf(paths), dir.name(), hops, truncated, depthBound, completeness,
                "STRUCTURAL_SEMANTIC_CONTRACT_AND_RUNTIME_EDGES");
    }

    private List<String> seedSymbols(String team, UUID repository, UUID generation, String commit, String symbol) {
        String like = "%" + symbol + "%";
        return jdbc.queryForList("""
                WITH allowed AS (
                  SELECT g.id FROM index_generations g
                  JOIN repositories r ON r.id=g.repository_id AND r.enabled AND r.configuration_revision=g.repository_revision
                  JOIN team_repository_access a ON a.repository_id=r.id AND a.team=?
                  WHERE r.id=? AND g.id=? AND g.commit_sha=?
                ), seeds AS (
                  SELECT coalesce(nullif(qualified_name,''),symbol) AS sym FROM code_nodes JOIN allowed ON allowed.id=generation_id
                  WHERE symbol ILIKE ? OR qualified_name ILIKE ?
                  UNION
                  SELECT symbol_key FROM semantic_symbols JOIN allowed ON allowed.id=generation_id WHERE symbol_key ILIKE ?
                  UNION
                  SELECT coalesce(nullif(symbol,''),canonical_key) FROM contracts JOIN allowed ON allowed.id=generation_id
                  WHERE symbol=? OR canonical_key=?
                  UNION
                  SELECT d.service FROM deployments d JOIN index_generations g
                    ON g.repository_id=d.repository_id AND g.repository_revision=d.repository_revision AND g.commit_sha=d.commit_sha
                  JOIN allowed ON allowed.id=g.id WHERE d.service=?
                )
                SELECT sym FROM seeds ORDER BY (sym=?) DESC,sym LIMIT ?
                """, String.class, team, repository, generation, commit, like, like, like, symbol, symbol, symbol, symbol, MAX_PATHS + 1);
    }

    private List<Edge> outboundEdges(String team, UUID repositoryId, UUID generationId, String from) {
        var edges = new ArrayList<Edge>();
        edges.addAll(jdbc.query("""
                SELECT coalesce(nullif(source.qualified_name,''),source.symbol), coalesce(nullif(target.qualified_name,''),target.symbol,''), e.edge_type, coalesce(e.evidence,''), e.confidence,
                       r.owner||'/'||r.name, g.commit_sha, g.id, source.file_path, source.start_line,r.id
                FROM code_edges e
                JOIN code_nodes source ON source.id=e.source_node AND source.generation_id=e.generation_id
                LEFT JOIN code_nodes target ON target.id=e.target_node AND target.generation_id=e.generation_id
                JOIN index_generations g ON g.id=e.generation_id
                JOIN repositories r ON r.id=g.repository_id AND r.enabled AND r.configuration_revision=g.repository_revision
                JOIN team_repository_access a ON a.repository_id=r.id AND a.team=?
                WHERE g.id=? AND g.repository_id=? AND coalesce(nullif(source.qualified_name,''),source.symbol)=?
                ORDER BY e.edge_type, coalesce(target.symbol,''), source.file_path, source.start_line
                LIMIT 101
                """, (rs, n) -> edge(rs), team, generationId, repositoryId, from));
        edges.addAll(jdbc.query("""
                SELECT caller.symbol_key, coalesce(target.symbol_key,''), 'SEMANTIC_'||edge.resolution_status,
                       edge.evidence, edge.confidence, r.owner||'/'||r.name, g.commit_sha, g.id,
                       site.file_path, site.start_line,r.id
                FROM semantic_call_edges edge
                JOIN semantic_symbols caller ON caller.id=edge.caller_symbol_id AND caller.generation_id=edge.generation_id
                LEFT JOIN semantic_symbols target ON target.id=edge.target_symbol_id AND target.generation_id=edge.generation_id
                JOIN semantic_call_sites site ON site.id=edge.call_site_id AND site.generation_id=edge.generation_id
                JOIN index_generations g ON g.id=edge.generation_id
                JOIN repositories r ON r.id=g.repository_id AND r.enabled AND r.configuration_revision=g.repository_revision
                JOIN team_repository_access a ON a.repository_id=r.id AND a.team=?
                WHERE g.id=? AND g.repository_id=? AND caller.symbol_key=?
                ORDER BY 3, coalesce(target.symbol_key,''), site.file_path, site.start_line
                LIMIT 101
                """, (rs, n) -> edge(rs), team, generationId, repositoryId, from));
        edges.addAll(contractOutbound(team, repositoryId, generationId, from));
        edges.addAll(serviceEdges(team, repositoryId, generationId, from, true));
        return edges;
    }

    private List<Edge> inboundEdges(String team, UUID repositoryId, UUID generationId, String to) {
        var edges = new ArrayList<Edge>();
        edges.addAll(jdbc.query("""
                SELECT coalesce(nullif(source.qualified_name,''),source.symbol), coalesce(nullif(target.qualified_name,''),target.symbol,''), e.edge_type, coalesce(e.evidence,''), e.confidence,
                       r.owner||'/'||r.name, g.commit_sha, g.id, source.file_path, source.start_line,r.id
                FROM code_edges e
                JOIN code_nodes source ON source.id=e.source_node AND source.generation_id=e.generation_id
                JOIN code_nodes target ON target.id=e.target_node AND target.generation_id=e.generation_id
                JOIN index_generations g ON g.id=e.generation_id
                JOIN repositories r ON r.id=g.repository_id AND r.enabled AND r.configuration_revision=g.repository_revision
                JOIN team_repository_access a ON a.repository_id=r.id AND a.team=?
                WHERE g.id=? AND g.repository_id=? AND coalesce(nullif(target.qualified_name,''),target.symbol)=?
                ORDER BY e.edge_type, source.symbol, source.file_path, source.start_line
                LIMIT 101
                """, (rs, n) -> edge(rs), team, generationId, repositoryId, to));
        edges.addAll(jdbc.query("""
                SELECT caller.symbol_key, coalesce(target.symbol_key,''), 'SEMANTIC_'||edge.resolution_status,
                       edge.evidence, edge.confidence, r.owner||'/'||r.name, g.commit_sha, g.id,
                       site.file_path, site.start_line,r.id
                FROM semantic_call_edges edge
                JOIN semantic_symbols caller ON caller.id=edge.caller_symbol_id AND caller.generation_id=edge.generation_id
                JOIN semantic_symbols target ON target.id=edge.target_symbol_id AND target.generation_id=edge.generation_id
                JOIN semantic_call_sites site ON site.id=edge.call_site_id AND site.generation_id=edge.generation_id
                JOIN index_generations g ON g.id=edge.generation_id
                JOIN repositories r ON r.id=g.repository_id AND r.enabled AND r.configuration_revision=g.repository_revision
                JOIN team_repository_access a ON a.repository_id=r.id AND a.team=?
                WHERE g.id=? AND g.repository_id=? AND target.symbol_key=?
                ORDER BY 3, caller.symbol_key, site.file_path, site.start_line
                LIMIT 101
                """, (rs, n) -> edge(rs), team, generationId, repositoryId, to));
        edges.addAll(contractInbound(team, repositoryId, generationId, to));
        edges.addAll(serviceEdges(team, repositoryId, generationId, to, false));
        return edges;
    }

    private List<Edge> contractOutbound(String team, UUID repositoryId, UUID generationId, String from) {
        return contractEdges(team, repositoryId, generationId, from, true);
    }

    private List<Edge> contractInbound(String team, UUID repositoryId, UUID generationId, String to) {
        return contractEdges(team, repositoryId, generationId, to, false);
    }

    private List<Edge> contractEdges(String team, UUID repositoryId, UUID generationId, String symbol, boolean outbound) {
        String local = outbound ? "provider_contract" : "consumer_contract";
        String peer = outbound ? "consumer_contract" : "provider_contract";
        String from = outbound ? "c" : "p";
        String to = outbound ? "p" : "c";
        String sql = """
                SELECT coalesce(nullif(%1$s.symbol,''),%1$s.canonical_key),coalesce(nullif(%2$s.symbol,''),%2$s.canonical_key),
                       'CONTRACT_'||c.contract_type||?, link.evidence::text,link.confidence,
                       pr.owner||'/'||pr.name,pg.commit_sha,pg.id,p.file_path,p.line,pr.id
                FROM contracts c
                JOIN index_generations g ON g.id=c.generation_id
                JOIN repositories r ON r.id=g.repository_id AND r.enabled AND r.configuration_revision=g.repository_revision
                JOIN team_repository_access a ON a.repository_id=r.id AND a.team=?
                JOIN contract_links link ON link.%3$s=c.id
                JOIN contracts p ON p.id=link.%4$s
                JOIN index_generations pg ON pg.id=p.generation_id AND pg.published
                JOIN repositories pr ON pr.id=pg.repository_id AND pr.enabled AND pr.configuration_revision=pg.repository_revision
                JOIN team_repository_access pa ON pa.repository_id=pr.id AND pa.team=a.team
                WHERE g.id=? AND r.id=? AND c.contract_type IN ('REST','KAFKA','MAVEN')
                  AND coalesce(nullif(c.symbol,''),c.canonical_key)=?
                ORDER BY 3,2,1,6,8,9,10,c.id,p.id LIMIT 101
                """.formatted(from,to,local,peer);
        return jdbc.query(sql, (rs,n) -> edge(rs), outbound ? "_EXPORT_TO_IMPORT" : "_IMPORT_FROM_EXPORT",
                team,generationId,repositoryId,symbol);
    }

    private List<Edge> serviceEdges(String team, UUID repositoryId, UUID generationId, String symbol, boolean outbound) {
        String local = outbound ? "source_deployment" : "destination_deployment";
        String remote = outbound ? "destination_deployment" : "source_deployment";
        String from = outbound ? "caller" : "callee";
        String to = outbound ? "callee" : "caller";
        String sql = """
                SELECT %1$s.service,%2$s.service,'RUNTIME_'||o.kind,
                       jsonb_build_object('provenance','OBSERVED','observation',o.id,'key',o.evidence_key,
                         'environment',caller.environment,'start',o.window_start,'end',o.window_end,
                         'method',o.http_method,'destination',o.destination,'count',o.event_count)::text,
                       1.0,pr.owner||'/'||pr.name,peer.commit_sha,pg.id,'',NULL,pr.id
                FROM index_generations g
                JOIN repositories r ON r.id=g.repository_id AND r.enabled AND r.configuration_revision=g.repository_revision
                JOIN team_repository_access a ON a.repository_id=r.id AND a.team=?
                JOIN deployments current ON current.repository_id=r.id AND current.repository_revision=g.repository_revision
                    AND current.commit_sha=g.commit_sha AND current.service=?
                JOIN runtime_observations o ON o.%3$s=current.id AND o.event_count>0
                JOIN deployments peer ON peer.id=o.%4$s AND peer.environment=current.environment
                JOIN deployments caller ON caller.id=o.source_deployment
                JOIN deployments callee ON callee.id=o.destination_deployment
                JOIN repositories pr ON pr.id=peer.repository_id AND pr.enabled AND pr.configuration_revision=peer.repository_revision
                JOIN team_repository_access pa ON pa.repository_id=pr.id AND pa.team=a.team
                JOIN LATERAL (SELECT g.id FROM index_generations g
                    WHERE g.repository_id=pr.id AND g.repository_revision=peer.repository_revision AND g.commit_sha=peer.commit_sha
                      AND %5$s ORDER BY g.generation DESC LIMIT 1) pg ON true
                WHERE g.id=? AND r.id=?
                ORDER BY o.window_end DESC,o.id LIMIT 101
                """.formatted(from,to,local,remote,com.wynk.codecontext.repo.RepositoryStore.COMPLETE_GENERATION_SQL);
        return jdbc.query(sql, (rs, n) -> edge(rs), team,symbol,generationId,repositoryId);
    }

    private static Edge edge(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Edge(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getDouble(5),
                rs.getString(6), rs.getString(7), rs.getObject(8, UUID.class), rs.getString(9),
                rs.getObject(10) == null ? null : rs.getInt(10), rs.getObject(11, UUID.class));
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
