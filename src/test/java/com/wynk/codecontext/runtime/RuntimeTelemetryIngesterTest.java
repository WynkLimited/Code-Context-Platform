package com.wynk.codecontext.runtime;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.Method;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuntimeTelemetryIngesterTest {
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void scheduleIsNoOpWhenPrometheusUrlOrHostsAreUnset() {
        JdbcTemplate jdbc = new JdbcTemplate() {
            @Override
            public int update(String sql, Object... args) {
                throw new AssertionError("disabled runtime ingestion must not touch the database: " + sql);
            }
        };
        var ingester = new RuntimeTelemetryIngester(jdbc, JsonMapper.builder().build(),
                "", "prometheus.example", "production", 15);
        assertDoesNotThrow(ingester::scheduleAndPoll);

        var missingEnv = new RuntimeTelemetryIngester(jdbc, JsonMapper.builder().build(),
                "https://prometheus.example/api/v1/query_range", "prometheus.example", "", 15);
        assertDoesNotThrow(missingEnv::scheduleAndPoll);
    }

    @Test
    void serviceGraphMetricsAreStoredAsServiceLevelNeverMethodLevel() throws Exception {
        UUID source = UUID.randomUUID();
        UUID destination = UUID.randomUUID();
        List<Object[]> inserts = new ArrayList<>();
        JdbcTemplate jdbc = new JdbcTemplate() {
            @Override
            public List<Map<String, Object>> queryForList(String sql, Object... args) {
                return List.of(
                        Map.of("id", source, "repository_id", 1, "environment", "production", "repository", "o/a"),
                        Map.of("id", destination, "repository_id", 2, "environment", "production", "repository", "o/b"));
            }

            @Override
            public int update(String sql, Object... args) {
                assertTrue(sql.contains("INSERT INTO runtime_observations"), sql);
                assertTrue(sql.contains("VALUES(?,?,?,'SERVICE','',?,?,?,?)"),
                        "service-graph rows must be kind SERVICE with empty destination: " + sql);
                inserts.add(args);
                return 1;
            }
        };
        var ingester = new RuntimeTelemetryIngester(jdbc, json, "https://prometheus.example",
                "prometheus.example", "production", 15);
        var series = json.readTree("""
            {"metric":{"__name__":"traces_service_graph_request_total",
              "client_deployment_id":"%s","server_deployment_id":"%s",
              "method":"com.acme.Orders#place","span_name":"POST /orders"},
             "values":[[1700000000,"10"],[1700000060,"25"]]}
            """.formatted(source, destination));
        Method persist = RuntimeTelemetryIngester.class.getDeclaredMethod("persist",
                tools.jackson.databind.JsonNode.class, MessageDigest.class);
        persist.setAccessible(true);
        assertEquals(1, persist.invoke(ingester, series, MessageDigest.getInstance("SHA-256")));

        assertEquals(1, inserts.size());
        Object[] args = inserts.getFirst();
        assertEquals(7, args.length, "no method/symbol column may be written");
        assertEquals(15L, args[5]);
        assertTrue(((String) args[6]).startsWith("otel-service-graph:"));
        for (Object arg : args) {
            assertTrue(arg == null || !String.valueOf(arg).contains("Orders#place"),
                    "metric labels must not leak into execution identity");
        }
    }

    @Test
    void rejectsSeriesWithoutDeploymentIdentity() throws Exception {
        var ingester = new RuntimeTelemetryIngester(new JdbcTemplate() {
            @Override
            public int update(String sql, Object... args) {
                throw new AssertionError("rejected series must not persist");
            }
        }, json, "https://prometheus.example", "prometheus.example", "production", 15);
        var series = json.readTree("""
            {"metric":{"__name__":"traces_service_graph_request_total"},"values":[[1,"1"],[2,"2"]]}""");
        Method persist = RuntimeTelemetryIngester.class.getDeclaredMethod("persist",
                tools.jackson.databind.JsonNode.class, MessageDigest.class);
        persist.setAccessible(true);
        assertThrows(Exception.class, () -> persist.invoke(ingester, series, MessageDigest.getInstance("SHA-256")));
    }
}
