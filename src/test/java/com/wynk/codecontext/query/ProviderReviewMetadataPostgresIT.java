package com.wynk.codecontext.query;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ProviderReviewMetadataPostgresIT {
    @Test void requiresCurrentAuthorizedPullHeadAndApprovedField() {
        var url=System.getenv().getOrDefault("DATABASE_URL","jdbc:postgresql://localhost:5432/code_context_test");
        var user=System.getenv().getOrDefault("DATABASE_USER","code_context");
        var pass=System.getenv().getOrDefault("DATABASE_PASSWORD","integration_test_password");
        var admin=new JdbcTemplate(new DriverManagerDataSource(url,user,pass));
        assertTrue(admin.queryForObject("SELECT current_database()",String.class).endsWith("_test"));
        for (String extension : List.of("vector","pgcrypto","pg_trgm"))
            admin.execute("CREATE EXTENSION IF NOT EXISTS "+extension+" WITH SCHEMA public");
        var schema="metadata_"+UUID.randomUUID().toString().replace("-","");
        admin.execute("CREATE SCHEMA "+schema);
        try {
            var ds=new DriverManagerDataSource(url+(url.contains("?")?"&":"?")+"currentSchema="+schema+",public",user,pass);
            Flyway.configure().dataSource(ds).schemas(schema).defaultSchema(schema)
                    .placeholders(Map.of("vectorDimensions","1024")).load().migrate();
            var jdbc=new JdbcTemplate(ds);
            UUID repo=jdbc.queryForObject("""
                INSERT INTO repositories(owner,name,clone_url,team,mirror_path) VALUES('fixture','review','','readers','') RETURNING id
                """,UUID.class);
            jdbc.update("INSERT INTO team_repository_access(team,repository_id) VALUES ('readers',?) ON CONFLICT DO NOTHING",repo);
            String head="b".repeat(40);
            jdbc.update("""
                INSERT INTO snapshot_pull_requests(repository_id,repository_revision,pull_number,base_commit,head_commit,state,provider_updated_at)
                VALUES (?,1,7,?,?,'OPEN',now())
                """,repo,"a".repeat(40),head);
            for (String field : List.of("title","body")) jdbc.update("""
                INSERT INTO provider_review_metadata(repository_id,repository_revision,pull_number,kind,field_key,field_value,evidence)
                VALUES (?,1,7,'PULL',?,?,jsonb_build_object('headCommit',?::text))
                """,repo,field,"value-"+field,head);
            var store=new ProviderReviewMetadataStore(jdbc);
            var policy=new ApprovedMetadataPolicy(true,"title","","","",store);
            var pull=(Map<?,?>) policy.projectPullRequestMetadata("readers",repo,1L,7L,head).get("pull");
            assertEquals(Map.of("title","value-title"),pull.get("values"));
            assertTrue(store.fieldsAtHead("foreign",repo,1L,7L,head,"PULL").isEmpty());
            String next="c".repeat(40);
            jdbc.update("UPDATE snapshot_pull_requests SET head_commit=? WHERE repository_id=?",next,repo);
            assertTrue(store.fieldsAtHead("readers",repo,1L,7L,head,"PULL").isEmpty());
            assertTrue(store.fieldsAtHead("readers",repo,1L,7L,next,"PULL").isEmpty());
            var repoRecord=new com.wynk.codecontext.repo.RepositoryStore(jdbc).find("fixture","review").orElseThrow();
            var payload=tools.jackson.databind.json.JsonMapper.builder().build()
                    .readTree("{\"title\":\"approved-title\",\"body\":\"withheld-body\"}");
            policy.acceptSignedPullFields(repoRecord,1L,7L,next,UUID.randomUUID(),payload);
            assertTrue(store.fieldsAtHead("readers",repo,1L,7L,next,"PULL").isEmpty());
            org.springframework.test.util.ReflectionTestUtils.setField(policy,"approvedRepositories","fixture/review");
            policy.acceptSignedPullFields(repoRecord,1L,7L,next,UUID.randomUUID(),payload);
            assertEquals(Map.of("title","approved-title"),store.fieldsAtHead("readers",repo,1L,7L,next,"PULL"));
            var serving=(Map<?,?>)policy.projectPullRequestMetadata("readers",repoRecord,1L,7L,next).get("pull");
            assertEquals(Map.of("title","approved-title"),serving.get("values"));
        } finally {
            admin.execute("DROP SCHEMA "+schema+" CASCADE");
        }
    }
}
