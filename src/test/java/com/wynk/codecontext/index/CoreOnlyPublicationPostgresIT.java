package com.wynk.codecontext.index;

import com.wynk.codecontext.CodeContextApplication;
import com.wynk.codecontext.mcp.CodeContextTools;
import com.wynk.codecontext.repo.RepositoryStore;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

class CoreOnlyPublicationPostgresIT {
    @Test void publishesPinnedCoreAndRetainsPriorCoreWithoutAnEmbeddingProvider(@TempDir Path root) throws Exception {
        var base=System.getenv().getOrDefault("DATABASE_URL","jdbc:postgresql://localhost:5432/code_context_test");
        var user=System.getenv().getOrDefault("DATABASE_USER","code_context");
        var password=System.getenv().getOrDefault("DATABASE_PASSWORD","integration_test_password");
        var admin=new JdbcTemplate(new DriverManagerDataSource(base,user,password));
        assertTrue(admin.queryForObject("SELECT current_database()",String.class).endsWith("_test"));
        for(String ext:java.util.List.of("vector","pgcrypto","pg_trgm"))
            admin.execute("CREATE EXTENSION IF NOT EXISTS "+ext+" WITH SCHEMA public");
        String schema="core_"+UUID.randomUUID().toString().replace("-","");
        admin.execute("CREATE SCHEMA "+schema);
        // Use the normal repository, job, Zoekt and MCP services against an actual local Git origin.
        var sources=Files.createDirectories(root.resolve("sources"));
        var mirror=Files.createDirectories(root.resolve("mirrors"));
        var source=Files.createDirectory(sources.resolve("origin"));
        try(var git=Git.init().setInitialBranch("main").setDirectory(source.toFile()).call();
            var ctx=new SpringApplicationBuilder(CodeContextApplication.class).run("--server.port=0",
                "--spring.datasource.url="+base+(base.contains("?")?"&":"?")+"currentSchema="+schema+",public",
                "--spring.datasource.username="+user,"--spring.datasource.password="+password,
                "--spring.flyway.schemas="+schema,"--spring.flyway.default-schema="+schema,
                "--spring.ai.model.embedding=none","--spring.ai.vectorstore.type=none",
                "--code-context.graphify.enabled=false","--code-context.local-git-root="+sources,
                "--code-context.repository-root="+mirror)) {
            var jdbc=ctx.getBean(JdbcTemplate.class);
            var repos=ctx.getBean(RepositoryStore.class);
            var repo=repos.insert("fixture","core",source.toUri().toString(),"readers","main","SERVICE",mirror.resolve("fixture/core").toString());
            jdbc.update("INSERT INTO team_repository_access(team,repository_id) VALUES('readers',?) ON CONFLICT DO NOTHING",repo.id());
            var index=ctx.getBean(IndexingService.class);
            String old=null,baseline=null;
            for(String method:java.util.List.of("first","second")) {
                Files.writeString(source.resolve("Example.java"),"class Example { void "+method+"() {} }");
                git.add().addFilepattern(".").call();
                String sha=git.commit().setMessage(method).setAuthor("fixture","fixture@example.test").call().name();
                UUID staged=null;
                if(old==null) {
                    staged=jdbc.queryForObject("""
                        INSERT INTO index_generations(repository_id,generation,commit_sha,repository_revision,text_ready)
                        VALUES(?,1,?,1,true) RETURNING id
                        """,UUID.class,repo.id(),sha);
                    ctx.getBean(com.wynk.codecontext.search.ZoektIndexer.class).index(repo,source,staged,sha);
                }
                UUID job=index.enqueue("fixture","core",sha,UUID.randomUUID().toString());
                await().atMost(Duration.ofSeconds(90)).untilAsserted(() -> assertEquals("SUCCEEDED",jdbc.queryForObject(
                    "SELECT state||coalesce(': '||error,'') FROM index_jobs WHERE id=?",String.class,job)));
                var complete=repos.resolveGeneration("readers",repo.id(),sha,RepositoryStore.Capability.COMPLETE).orElseThrow();
                if(staged!=null) assertEquals(staged,complete.generation(),"retry must reuse the staged text generation");
                assertTrue(repos.resolveGeneration("readers",repo.id(),sha,RepositoryStore.Capability.EMBEDDINGS).isEmpty());
                assertEquals("disabled",jdbc.queryForObject("SELECT embedding_metadata->>'mode' FROM index_generations WHERE id=?",String.class,complete.generation()));
                assertTrue(jdbc.queryForObject("SELECT count(*) FROM code_nodes WHERE generation_id=? AND symbol=?",Integer.class,complete.generation(),method)>0);
                if(old!=null) {
                    var retained=repos.resolveGeneration("readers",repo.id(),old,RepositoryStore.Capability.COMPLETE).orElseThrow();
                    var contractStore=ctx.getBean(com.wynk.codecontext.port.contract.PostgresContractIndexStore.class);
                    assertEquals(old,contractStore.atGeneration(repo.id(),retained.generation()).orElseThrow().index().commit());
                }
                if(old!=null) baseline=old;
                old=sha;
            }
            SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("readers","unused","ROLE_TEAM"));
            var mcpTools=ctx.getBean(CodeContextTools.class);
            assertTrue(mcpTools.semantic_search("example","fixture/core",3).contains("EMBEDDINGS_DISABLED"));
            var now=java.time.Instant.now();
            var previous=UUID.randomUUID();
            var current=UUID.randomUUID();
            var deployment=ctx.getBean(com.wynk.codecontext.runtime.DeploymentController.class);
            var adminAuth=new TestingAuthenticationToken("readers","unused","ROLE_ADMIN");
            String artifact="sha256:"+"a".repeat(64);
            deployment.record("fixture","core",previous,new com.wynk.codecontext.runtime.DeploymentController.Release(
                    "core-service","staging",baseline,artifact,now.minusSeconds(120)),adminAuth);
            deployment.record("fixture","core",current,new com.wynk.codecontext.runtime.DeploymentController.Release(
                    "core-service","staging",old,artifact,now.minusSeconds(60)),adminAuth);
            var incident=mcpTools.incident_context("fixture/core","core-service","staging",java.time.Instant.now().toString(),1);
            var json=ctx.getBean(tools.jackson.databind.json.JsonMapper.class);
            assertEquals("UNAVAILABLE",json.valueToTree(incident).path("deployments").path(0).path("lastKnownGood").path("status").asText());
            UUID event=UUID.randomUUID();
            var health=new com.wynk.codecontext.runtime.DeploymentController.Health("GOOD",now.minusSeconds(100),"healthcheck");
            deployment.health("fixture","core",previous,event,health,adminAuth);
            deployment.health("fixture","core",previous,event,health,adminAuth);
            incident=mcpTools.incident_context("fixture/core","core-service","staging",java.time.Instant.now().toString(),1);
            var knownGood=json.valueToTree(incident).path("deployments").path(0).path("lastKnownGood");
            assertEquals("ATTESTED_GOOD",knownGood.path("status").asText());
            assertEquals(baseline,knownGood.path("commit").asText());
            assertEquals(event.toString(),knownGood.path("event").asText());
        } finally {
            SecurityContextHolder.clearContext();
            admin.execute("DROP SCHEMA "+schema+" CASCADE");
        }
    }
}
