package com.wynk.codecontext.runtime;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuntimeTelemetryPostgresIT {
    @Test void recoversExpiredClaimsWithoutTakingAnotherEnvironmentsWork() {
        var url=System.getenv().getOrDefault("DATABASE_URL","jdbc:postgresql://localhost:5432/code_context_test");
        var user=System.getenv().getOrDefault("DATABASE_USER","code_context");
        var password=System.getenv().getOrDefault("DATABASE_PASSWORD","integration_test_password");
        var admin=new JdbcTemplate(new DriverManagerDataSource(url,user,password));
        assertTrue(admin.queryForObject("SELECT current_database()",String.class).endsWith("_test"));
        var schema="runtime_"+UUID.randomUUID().toString().replace("-","");
        admin.execute("CREATE SCHEMA "+schema);
        try {
            var jdbc=new JdbcTemplate(new DriverManagerDataSource(url+(url.contains("?")?"&":"?")+"currentSchema="+schema+",public",user,password));
            var migration=new org.springframework.core.io.ClassPathResource("db/migration/V27__runtime_telemetry_ingestion.sql");
            new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(migration).execute(jdbc.getDataSource());
            UUID retry=expired(jdbc,"staging",1,60);
            UUID terminal=expired(jdbc,"staging",3,90);
            UUID otherEnvironment=expired(jdbc,"test",1,120);
            // A loopback Prometheus endpoint is rejected by the outbound-address guard before any HTTP request.
            new RuntimeTelemetryIngester(jdbc,JsonMapper.builder().build(),"https://127.0.0.1","127.0.0.1","staging",15)
                    .scheduleAndPoll();
            assertEquals("QUEUED:2",state(jdbc,retry));
            assertEquals("FAILED:3",state(jdbc,terminal));
            assertEquals("RUNNING:1",state(jdbc,otherEnvironment));
        } finally {
            admin.execute("DROP SCHEMA "+schema+" CASCADE");
        }
    }

    private UUID expired(JdbcTemplate jdbc,String environment,int attempt,int minutesAgo) {
        return jdbc.queryForObject("""
            INSERT INTO runtime_ingestion_checkpoints(environment,prometheus_query,window_start,window_end,
                state,attempt,available_at,updated_at)
            VALUES (?,'metric',now()-make_interval(mins=>?)-interval '1 minute',
                now()-make_interval(mins=>?),'RUNNING',?,now()-interval '30 minutes',now()-interval '30 minutes')
            RETURNING id
            """,UUID.class,environment,minutesAgo,minutesAgo,attempt);
    }

    private String state(JdbcTemplate jdbc,UUID id) {
        return jdbc.queryForObject("SELECT state||':'||attempt FROM runtime_ingestion_checkpoints WHERE id=?",String.class,id);
    }
}
