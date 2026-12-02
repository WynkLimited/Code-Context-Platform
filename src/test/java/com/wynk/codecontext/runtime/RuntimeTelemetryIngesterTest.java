package com.wynk.codecontext.runtime;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class RuntimeTelemetryIngesterTest {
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
}
