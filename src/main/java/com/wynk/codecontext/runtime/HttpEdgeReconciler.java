package com.wynk.codecontext.runtime;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Reconciles static HTTP contract links with observed OTel route telemetry and telemetry coverage
 * into {@code http_edge_evidence} and {@code service_edges}.
 */
@Service
public class HttpEdgeReconciler {

    public enum EdgeState {
        CONFIRMED,
        OBSERVED_ONLY,
        STATIC_ONLY_ACTIVE_UNKNOWN,
        PROBABLY_DEAD,
        INFERRED
    }

    private final JdbcTemplate jdbc;

    public HttpEdgeReconciler(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Reconcile static REST contracts and runtime HTTP_ROUTE observations for an environment.
     * Absent telemetry never classifies an edge as PROBABLY_DEAD unless both caller and callee
     * have 30 days of telemetry coverage.
     */
    public int reconcileEnvironment(String environment, Instant asOf) {
        if (jdbc == null || environment == null || environment.isBlank()) return 0;
        String env = environment.strip().toLowerCase(Locale.ROOT);
        Instant cutoff = asOf == null ? Instant.now() : asOf;
        Instant thirtyDaysAgo = cutoff.minus(30, ChronoUnit.DAYS);
        Timestamp cutoffTs = Timestamp.from(cutoff);
        Timestamp window30dTs = Timestamp.from(thirtyDaysAgo);
        int updated = 0;

        // 1. Static REST links (both RESOLVED and INFERRED/AMBIGUOUS)
        var staticEdges = jdbc.queryForList("""
                SELECT l.id AS link_id, l.confidence,
                       pg.repository_id AS callee_repo_id, cg.repository_id AS caller_repo_id,
                       p.canonical_key AS provider_key, c.canonical_key AS consumer_key,
                       p.file_path AS callee_file, p.line AS callee_line,
                       c.file_path AS caller_file, c.line AS caller_line,
                       coalesce(c.metadata->>'callingMethod', c.symbol) AS caller_symbol,
                       coalesce(c.metadata->>'provenance',
                         CASE WHEN split_part(c.canonical_key,':',2)='_' THEN 'INFERRED' ELSE 'DERIVED' END) AS static_provenance,
                       coalesce(ps.name, pr.name) AS callee_service,
                       coalesce(cs.name, cr.name) AS caller_service
                FROM contract_links l
                JOIN contracts p ON p.id = l.provider_contract AND p.contract_type = 'REST' AND p.role = 'EXPORT'
                JOIN contracts c ON c.id = l.consumer_contract AND c.contract_type = 'REST' AND c.role = 'IMPORT'
                JOIN index_generations pg ON pg.id = p.generation_id AND pg.published
                JOIN index_generations cg ON cg.id = c.generation_id AND cg.published
                JOIN repositories pr ON pr.id = pg.repository_id AND pr.enabled
                JOIN repositories cr ON cr.id = cg.repository_id AND cr.enabled
                LEFT JOIN services ps ON ps.repository_id = pr.id
                LEFT JOIN services cs ON cs.repository_id = cr.id
                """, List.of().toArray());

        for (var row : staticEdges) {
            String providerKey = String.valueOf(row.get("provider_key"));
            String consumerKey = String.valueOf(row.get("consumer_key"));
            String[] parts = providerKey.split(":", 4);
            if (parts.length < 4) continue;
            String method = parts[2];
            String route = parts[3];
            String callerService = String.valueOf(row.get("caller_service"));
            String calleeService = String.valueOf(row.get("callee_service"));
            UUID callerRepoId = (UUID) row.get("caller_repo_id");
            UUID calleeRepoId = (UUID) row.get("callee_repo_id");
            String staticProv = String.valueOf(row.get("static_provenance"));
            double staticConf = ((Number) row.get("confidence")).doubleValue();
            boolean inferred = "INFERRED".equals(staticProv) || "_".equals(consumerKey.split(":", 4)[1]);

            var obs = jdbc.queryForList("""
                    SELECT sum(o.event_count) AS total_events,
                           min(o.window_start) AS first_seen,
                           max(o.window_end) AS last_seen,
                           sum(o.event_count) / GREATEST(1.0, sum(EXTRACT(EPOCH FROM (o.window_end - o.window_start)))) AS rps
                    FROM runtime_observations o
                    JOIN deployments s ON s.id = o.source_deployment
                    JOIN deployments t ON t.id = o.destination_deployment
                    WHERE s.environment = ? AND t.environment = ?
                      AND s.repository_id = ? AND t.repository_id = ?
                      AND o.kind = 'HTTP_ROUTE' AND o.destination = ?
                      AND (o.http_method IS NULL OR o.http_method = ?)
                      AND o.window_end <= ? AND o.window_end >= ?
                    """, env, env, callerRepoId, calleeRepoId, route, method, cutoffTs, window30dTs);

            var obsRow = obs.isEmpty() ? Map.<String, Object>of() : obs.getFirst();
            long events = obsRow.get("total_events") instanceof Number n ? n.longValue() : 0L;
            EdgeState state;
            double confidence;
            if (inferred) {
                state = EdgeState.INFERRED;
                confidence = Math.min(staticConf, 0.45);
            } else if (events > 0) {
                state = EdgeState.CONFIRMED;
                confidence = Math.max(staticConf, 0.95);
            } else if (hasThirtyDayTelemetryCoverage(callerRepoId, env, window30dTs, cutoffTs)
                    && hasThirtyDayTelemetryCoverage(calleeRepoId, env, window30dTs, cutoffTs)) {
                state = EdgeState.PROBABLY_DEAD;
                confidence = staticConf;
            } else {
                state = EdgeState.STATIC_ONLY_ACTIVE_UNKNOWN;
                confidence = staticConf;
            }

            upsertEvidence(env, callerRepoId, calleeRepoId, callerService, calleeService, method, route,
                    "STATIC_CODE", staticProv, staticConf,
                    (String) row.get("caller_file"), (Integer) row.get("caller_line"), (String) row.get("caller_symbol"),
                    (String) row.get("callee_file"), (Integer) row.get("callee_line"));

            if (events > 0) {
                upsertEvidence(env, callerRepoId, calleeRepoId, callerService, calleeService, method, route,
                        "OTEL_TELEMETRY", "OBSERVED", 0.95,
                        (String) row.get("caller_file"), (Integer) row.get("caller_line"), (String) row.get("caller_symbol"),
                        (String) row.get("callee_file"), (Integer) row.get("callee_line"));
            }

            updated += upsertServiceEdge(env, callerRepoId, calleeRepoId, callerService, calleeService, method, route,
                    state, staticProv, confidence,
                    obsRow.get("rps") instanceof Number r ? r.doubleValue() : 0.0,
                    (Timestamp) obsRow.get("first_seen"), (Timestamp) obsRow.get("last_seen"),
                    (String) row.get("caller_file"), (Integer) row.get("caller_line"), (String) row.get("caller_symbol"),
                    (String) row.get("callee_file"), (Integer) row.get("callee_line"));
        }

        // 2. Observed-only HTTP_ROUTE observations that have no static service_edge yet
        var observedRoutes = jdbc.queryForList("""
                SELECT s.repository_id AS caller_repo_id, t.repository_id AS callee_repo_id,
                       s.service AS caller_service, t.service AS callee_service,
                       coalesce(o.http_method, 'GET') AS http_method, o.destination AS route_template,
                       min(o.window_start) AS first_seen, max(o.window_end) AS last_seen,
                       sum(o.event_count) / GREATEST(1.0, sum(EXTRACT(EPOCH FROM (o.window_end - o.window_start)))) AS rps
                FROM runtime_observations o
                JOIN deployments s ON s.id = o.source_deployment
                JOIN deployments t ON t.id = o.destination_deployment
                WHERE s.environment = ? AND t.environment = ?
                  AND o.kind = 'HTTP_ROUTE' AND o.destination <> '' AND o.event_count > 0
                  AND o.window_end <= ? AND o.window_end >= ?
                GROUP BY 1, 2, 3, 4, 5, 6
                """, env, env, cutoffTs, window30dTs);

        for (var obs : observedRoutes) {
            String callerSvc = String.valueOf(obs.get("caller_service"));
            String calleeSvc = String.valueOf(obs.get("callee_service"));
            String method = String.valueOf(obs.get("http_method"));
            String route = String.valueOf(obs.get("route_template"));
            UUID callerRepoId = (UUID) obs.get("caller_repo_id");
            UUID calleeRepoId = (UUID) obs.get("callee_repo_id");

            Integer existing = jdbc.queryForObject("""
                    SELECT count(*) FROM service_edges
                    WHERE environment=? AND caller_service=? AND callee_service=? AND http_method=? AND route_template=?
                    """, Integer.class, env, callerSvc, calleeSvc, method, route);
            if (existing != null && existing > 0) continue;

            upsertEvidence(env, callerRepoId, calleeRepoId, callerSvc, calleeSvc, method, route,
                    "OTEL_TELEMETRY", "OBSERVED", 0.90, null, null, null, null, null);
            updated += upsertServiceEdge(env, callerRepoId, calleeRepoId, callerSvc, calleeSvc, method, route,
                    EdgeState.OBSERVED_ONLY, null, 0.90,
                    obs.get("rps") instanceof Number r ? r.doubleValue() : 0.0,
                    (Timestamp) obs.get("first_seen"), (Timestamp) obs.get("last_seen"),
                    null, null, null, null, null);
        }
        return updated;
    }

    private boolean hasThirtyDayTelemetryCoverage(UUID repositoryId, String environment, Timestamp start, Timestamp end) {
        if (repositoryId == null) return false;
        var rows = jdbc.queryForList("""
                SELECT min(window_start) AS earliest, max(window_end) AS latest, count(*) AS windows
                FROM telemetry_coverage
                WHERE repository_id = ? AND environment = ? AND instrumented = true
                  AND window_end <= ? AND window_end >= ?
                """, repositoryId, environment, end, start);
        if (rows.isEmpty()) return false;
        var r = rows.getFirst();
        if (!(r.get("earliest") instanceof Timestamp earliest) || !(r.get("latest") instanceof Timestamp latest)) {
            return false;
        }
        long spanDays = ChronoUnit.DAYS.between(earliest.toInstant(), latest.toInstant());
        return spanDays >= 29;
    }

    private void upsertEvidence(String env, UUID callerRepoId, UUID calleeRepoId, String callerSvc, String calleeSvc,
                                String method, String route, String sourceKind, String provenance, double confidence,
                                String callerFile, Integer callerLine, String callerSymbol,
                                String calleeFile, Integer calleeLine) {
        UUID id = UUID.nameUUIDFromBytes(("ev:" + env + ":" + callerSvc + ":" + calleeSvc + ":" + method + ":" + route + ":" + sourceKind)
                .getBytes(StandardCharsets.UTF_8));
        jdbc.update("""
                INSERT INTO http_edge_evidence(
                    id, environment, caller_repository_id, callee_repository_id, caller_service, callee_service,
                    http_method, route_template, source_kind, provenance, confidence,
                    caller_file, caller_line, caller_symbol, callee_file, callee_line)
                VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                ON CONFLICT (environment, caller_service, callee_service, http_method, route_template, source_kind)
                DO UPDATE SET provenance = excluded.provenance,
                              confidence = excluded.confidence,
                              caller_file = coalesce(excluded.caller_file, http_edge_evidence.caller_file),
                              caller_line = coalesce(excluded.caller_line, http_edge_evidence.caller_line),
                              caller_symbol = coalesce(excluded.caller_symbol, http_edge_evidence.caller_symbol),
                              callee_file = coalesce(excluded.callee_file, http_edge_evidence.callee_file),
                              callee_line = coalesce(excluded.callee_line, http_edge_evidence.callee_line),
                              observed_at = now()
                """, id, env, callerRepoId, calleeRepoId, callerSvc, calleeSvc, method, route, sourceKind, provenance, confidence,
                callerFile, callerLine, callerSymbol, calleeFile, calleeLine);
    }

    private int upsertServiceEdge(String env, UUID callerRepoId, UUID calleeRepoId, String callerSvc, String calleeSvc,
                                  String method, String route, EdgeState state, String staticProvenance, double confidence,
                                  double rps, Timestamp firstSeen, Timestamp lastSeen,
                                  String callerFile, Integer callerLine, String callerSymbol,
                                  String calleeFile, Integer calleeLine) {
        UUID id = UUID.nameUUIDFromBytes(("edge:" + env + ":" + callerSvc + ":" + calleeSvc + ":" + method + ":" + route)
                .getBytes(StandardCharsets.UTF_8));
        return jdbc.update("""
                INSERT INTO service_edges(
                    id, environment, caller_repository_id, callee_repository_id, caller_service, callee_service,
                    http_method, route_template, state, static_provenance, confidence,
                    observed_rps, first_seen, last_seen,
                    caller_file, caller_line, caller_symbol, callee_file, callee_line)
                VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                ON CONFLICT (environment, caller_service, callee_service, http_method, route_template)
                DO UPDATE SET state = excluded.state,
                              static_provenance = excluded.static_provenance,
                              confidence = excluded.confidence,
                              observed_rps = excluded.observed_rps,
                              first_seen = coalesce(excluded.first_seen, service_edges.first_seen),
                              last_seen = coalesce(excluded.last_seen, service_edges.last_seen),
                              caller_file = coalesce(excluded.caller_file, service_edges.caller_file),
                              caller_line = coalesce(excluded.caller_line, service_edges.caller_line),
                              caller_symbol = coalesce(excluded.caller_symbol, service_edges.caller_symbol),
                              callee_file = coalesce(excluded.callee_file, service_edges.callee_file),
                              callee_line = coalesce(excluded.callee_line, service_edges.callee_line),
                              updated_at = now()
                """, id, env, callerRepoId, calleeRepoId, callerSvc, calleeSvc, method, route, state.name(),
                staticProvenance, confidence, rps, firstSeen, lastSeen,
                callerFile, callerLine, callerSymbol, calleeFile, calleeLine);
    }
}
