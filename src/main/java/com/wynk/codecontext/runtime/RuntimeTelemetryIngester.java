package com.wynk.codecontext.runtime;

import com.wynk.codecontext.security.AuditRedaction;
import com.wynk.codecontext.security.OutboundUrlGuard;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.net.ssl.HttpsURLConnection;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Schedules bounded Prometheus range queries for the OpenTelemetry service-graph counter and
 * persists observations through the existing deployment ACL path. Disabled unless the query URL
 * and host allowlist are configured.
 */
@Service
public class RuntimeTelemetryIngester {
    private static final Logger LOGGER = LoggerFactory.getLogger(RuntimeTelemetryIngester.class);
    private static final String METRIC = "traces_service_graph_request_total";

    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final String queryUrl;
    private final String allowedHosts;
    private final String environment;
    private final int lookbackMinutes;

    public RuntimeTelemetryIngester(JdbcTemplate jdbc, JsonMapper json,
                                    @Value("${code-context.runtime-prometheus-url:}") String queryUrl,
                                    @Value("${code-context.runtime-prometheus-hosts:}") String allowedHosts,
                                    @Value("${code-context.runtime-environment:}") String environment,
                                    @Value("${code-context.runtime-lookback-minutes:15}") int lookbackMinutes) {
        this.jdbc = jdbc;
        this.json = json;
        this.queryUrl = queryUrl == null ? "" : queryUrl;
        this.allowedHosts = allowedHosts == null ? "" : allowedHosts;
        this.environment = environment == null ? "" : environment;
        this.lookbackMinutes = Math.max(5, Math.min(60, lookbackMinutes));
    }

    @Scheduled(fixedDelayString = "${RUNTIME_INGEST_POLL_MS:60000}")
    public void scheduleAndPoll() {
        if (queryUrl.isBlank() || allowedHosts.isBlank() || environment.isBlank()) return;
        Instant end = Instant.now().truncatedTo(ChronoUnit.MINUTES);
        Instant start = end.minus(Duration.ofMinutes(lookbackMinutes));
        jdbc.update("""
            INSERT INTO runtime_ingestion_checkpoints(environment,prometheus_query,window_start,window_end,state)
            VALUES(?,?,?,?, 'QUEUED')
            ON CONFLICT(environment,window_start,window_end) DO NOTHING
            """, environment, METRIC, Timestamp.from(start), Timestamp.from(end));
        List<UUID> claimed = jdbc.query("""
            WITH candidate AS (
              SELECT id FROM runtime_ingestion_checkpoints
               WHERE state='QUEUED' AND available_at<=now()
               ORDER BY available_at FOR UPDATE SKIP LOCKED LIMIT 1)
            UPDATE runtime_ingestion_checkpoints c
               SET state='RUNNING',attempt=attempt+1,updated_at=now()
              FROM candidate WHERE c.id=candidate.id
            RETURNING c.id
            """, (rs, n) -> rs.getObject(1, UUID.class));
        if (claimed.isEmpty()) return;
        process(claimed.getFirst());
    }

    private void process(UUID id) {
        Map<String, Object> row = jdbc.queryForMap("""
            SELECT environment,window_start,window_end,attempt FROM runtime_ingestion_checkpoints WHERE id=?
            """, id);
        try {
            Instant start = ((Timestamp) row.get("window_start")).toInstant();
            Instant end = ((Timestamp) row.get("window_end")).toInstant();
            JsonNode matrix = query(start, end);
            int accepted = 0;
            int rejected = 0;
            var digest = MessageDigest.getInstance("SHA-256");
            for (JsonNode series : matrix.path("data").path("result")) {
                try {
                    accepted += persist(series, digest);
                } catch (Exception failure) {
                    rejected++;
                    LOGGER.warn("runtime.observation.rejected cause={}", AuditRedaction.redact(failure.toString()));
                }
            }
            jdbc.update("""
                UPDATE runtime_ingestion_checkpoints
                   SET state='SUCCEEDED',observations_accepted=?,observations_rejected=?,
                       evidence_digest=?,error=NULL,updated_at=now()
                 WHERE id=?
                """, accepted, rejected, HexFormat.of().formatHex(digest.digest()), id);
        } catch (Exception failure) {
            String message = AuditRedaction.redact(String.valueOf(failure.getMessage()));
            if (message.length() > 500) message = message.substring(0, 500);
            jdbc.update("""
                UPDATE runtime_ingestion_checkpoints
                   SET state=CASE WHEN attempt>=3 THEN 'FAILED' ELSE 'QUEUED' END,
                       error=?, updated_at=now(),
                       available_at=now() + make_interval(secs => LEAST(300, 5 * power(2, GREATEST(attempt-1,0))::int))
                 WHERE id=?
                """, message, id);
        }
    }

    private int persist(JsonNode series, MessageDigest digest) throws Exception {
        JsonNode labels = series.path("metric");
        if (!METRIC.equals(labels.path("__name__").asText())) throw new IOException("unexpected metric");
        var values = series.path("values");
        if (!values.isArray() || values.size() < 2 || values.size() > 3601) throw new IOException("invalid window");
        BigDecimal first=null, previous=null;
        long startMillis=0, endMillis=0;
        for (JsonNode sample : values) {
            if (!sample.isArray() || sample.size()!=2) throw new IOException("invalid counter sample");
            long at=new BigDecimal(sample.get(0).asText()).movePointRight(3).longValueExact();
            BigDecimal value=new BigDecimal(sample.get(1).asText());
            if(value.signum()<0 || (previous!=null && (at<=endMillis || value.compareTo(previous)<0)))
                throw new IOException("counter reset or unordered samples");
            if(first==null) { first=value; startMillis=at; }
            previous=value;
            endMillis=at;
        }
        long count=previous.subtract(first).longValueExact();
        Instant windowStart=Instant.ofEpochMilli(startMillis);
        Instant windowEnd=Instant.ofEpochMilli(endMillis);
        if (Duration.between(windowStart, windowEnd).compareTo(Duration.ofHours(1)) > 0)
            throw new IOException("window exceeds one hour");
        UUID source = resolveDeploymentId(labels, "client_deployment_id", "client", "client_service_version", windowStart, windowEnd);
        UUID destination = resolveDeploymentId(labels, "server_deployment_id", "server", "server_service_version", windowStart, windowEnd);
        String seriesKey = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(json.writeValueAsBytes(labels)));
        digest.update(seriesKey.getBytes(StandardCharsets.UTF_8));
        UUID observationId = UUID.nameUUIDFromBytes(("otel:" + seriesKey + ":" + windowStart + ":" + windowEnd)
                .getBytes(StandardCharsets.UTF_8));
        var deployments = jdbc.queryForList("""
            SELECT d.id,d.repository_id,d.service,d.environment,r.owner||'/'||r.name AS repository
            FROM deployments d
            JOIN repositories r ON r.id=d.repository_id AND r.enabled AND r.configuration_revision=d.repository_revision
            WHERE d.id IN (?,?) AND d.environment=? AND d.started_at<=? AND (d.ended_at IS NULL OR d.ended_at>=?)
            """, source, destination, environment, Timestamp.from(windowStart), Timestamp.from(windowEnd));
        if (deployments.size() != 2) throw new IOException("deployment identity unavailable");
        Map<String, Object> sourceRow = deployments.stream().filter(d -> source.equals(d.get("id"))).findFirst().orElseThrow();
        Map<String, Object> destinationRow = deployments.stream().filter(d -> destination.equals(d.get("id"))).findFirst().orElseThrow();
        if (!sourceRow.get("environment").equals(destinationRow.get("environment")))
            throw new IOException("cross-environment observation rejected");
        String route = httpRouteDestination(labels);
        String kind = route == null ? "SERVICE" : "HTTP_ROUTE";
        String destinationPath = route == null ? "" : route;
        int changed = jdbc.update("""
            INSERT INTO runtime_observations(id,source_deployment,destination_deployment,kind,destination,
              window_start,window_end,event_count,evidence_key,http_method)
            VALUES(?,?,?,?,?,?,?,?,?,?)
            ON CONFLICT DO NOTHING
            """, observationId, source, destination, kind, destinationPath,
                Timestamp.from(windowStart), Timestamp.from(windowEnd), count,
                "otel-service-graph:" + seriesKey, route==null ? null : httpMethod(labels));
        recordTelemetryCoverage(sourceRow, windowStart, windowEnd, count);
        recordTelemetryCoverage(destinationRow, windowStart, windowEnd, count);
        return changed;
    }

    private UUID resolveDeploymentId(JsonNode labels, String idLabel, String serviceLabel, String versionLabel,
                                     Instant windowStart, Instant windowEnd) throws IOException {
        String rawId = labels.path(idLabel).asText("");
        if (!rawId.isBlank()) {
            return UUID.fromString(rawId);
        }
        String serviceName = labels.path(serviceLabel).asText("").strip();
        if (serviceName.isBlank()) {
            throw new IOException("missing deployment and service identity");
        }
        String commitSha = labels.path(versionLabel).asText("").strip();
        var ids = jdbc.query("""
                SELECT d.id
                FROM deployments d
                JOIN repositories r ON r.id=d.repository_id AND r.enabled AND r.configuration_revision=d.repository_revision
                LEFT JOIN services s ON s.repository_id=r.id
                LEFT JOIN service_aliases sa ON sa.service_id=s.id AND sa.environment IN (?, '*')
                WHERE d.environment=? AND d.started_at<=? AND (d.ended_at IS NULL OR d.ended_at>=?)
                  AND (lower(d.service)=lower(?) OR lower(sa.alias)=lower(?))
                  AND (?='' OR d.commit_sha=?)
                ORDER BY d.started_at DESC, d.id
                LIMIT 1
                """, (rs, n) -> rs.getObject(1, UUID.class),
                environment, environment, Timestamp.from(windowStart), Timestamp.from(windowEnd),
                serviceName, serviceName, commitSha, commitSha);
        if (ids.isEmpty()) throw new IOException("deployment identity unavailable for service " + serviceName);
        return ids.getFirst();
    }

    private void recordTelemetryCoverage(Map<String, Object> deploymentRow, Instant windowStart, Instant windowEnd, long count) {
        if (!(deploymentRow.get("repository_id") instanceof UUID repoId)) return;
        String svc = String.valueOf(deploymentRow.get("service"));
        String env = String.valueOf(deploymentRow.get("environment"));
        UUID covId = UUID.nameUUIDFromBytes(("cov:" + repoId + ":" + svc + ":" + env + ":" + windowStart + ":" + windowEnd)
                .getBytes(StandardCharsets.UTF_8));
        jdbc.update("""
                INSERT INTO telemetry_coverage(id, repository_id, service, environment, window_start, window_end, instrumented, observation_count)
                VALUES(?,?,?,?,?,?,true,?)
                ON CONFLICT (repository_id, service, environment, window_start, window_end)
                DO UPDATE SET instrumented = true, observation_count = telemetry_coverage.observation_count + excluded.observation_count
                """, covId, repoId, svc, env, Timestamp.from(windowStart), Timestamp.from(windowEnd), count);
    }

    private static String httpMethod(JsonNode labels) {
        for (String key : List.of("server_http_request_method","http_request_method","http_method","span_name")) {
            String value=labels.path(key).asText("").split(" ",2)[0].toUpperCase(java.util.Locale.ROOT);
            if(value.matches("GET|POST|PUT|PATCH|DELETE|HEAD|OPTIONS")) return value;
        }
        return null;
    }

    static String httpRouteDestination(JsonNode labels) {
        for (String key : List.of("server_http_route","http_route","span_name")) {
            String route=labels.path(key).asText("").strip();
            if ("span_name".equals(key)) {
                // A span name alone can contain a raw URI. Only accept a templated operation.
                if (!route.matches("(GET|POST|PUT|PATCH|DELETE|HEAD|OPTIONS) /[^ ]*\\{[^ ]+\\}[^ ]*")) continue;
                route=route.substring(route.indexOf(' ')+1);
            }
            if(route.length()<=255 && route.matches("/[A-Za-z0-9_./{}:-]*")) return route;
        }
        return null;
    }

    private JsonNode query(Instant start, Instant end) throws Exception {
        List<String> hosts = List.of(allowedHosts.split(","));
        String encoded = URLEncoder.encode(METRIC + "{client_deployment_id=~\".+\",server_deployment_id=~\".+\"}",
                StandardCharsets.UTF_8);
        String path = queryUrl.replaceAll("/+$", "") + "/api/v1/query_range";
        String query = "query=" + encoded
                + "&start=" + start.getEpochSecond() + "&end=" + end.getEpochSecond() + "&step=60";
        URI uri = OutboundUrlGuard.requireAllowlistedHttpsWithQuery(path, query, hosts, InetAddress::getAllByName);
        var request = (HttpsURLConnection) uri.toURL().openConnection(Proxy.NO_PROXY);
        request.setRequestMethod("GET");
        request.setConnectTimeout(3_000);
        request.setReadTimeout(5_000);
        request.setInstanceFollowRedirects(false);
        try {
            if (request.getResponseCode() != 200) throw new IOException("prometheus query failed");
            try (var stream = request.getInputStream()) {
                byte[] bytes = stream.readNBytes(4 * 1024 * 1024 + 1);
                if (bytes.length > 4 * 1024 * 1024) throw new IOException("prometheus response too large");
                JsonNode body = json.readTree(bytes);
                if (!"success".equals(body.path("status").asText())
                        || !"matrix".equals(body.path("data").path("resultType").asText()))
                    throw new IOException("prometheus matrix unavailable");
                return body;
            }
        } finally {
            request.disconnect();
        }
    }
}
