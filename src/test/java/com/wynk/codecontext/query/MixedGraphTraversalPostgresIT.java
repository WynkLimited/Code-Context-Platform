package com.wynk.codecontext.query;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class MixedGraphTraversalPostgresIT {
    @Test void followsOnlyBoundAuthorizedLinksAcrossGenerationsInBothDirections() {
        var url = System.getenv().getOrDefault("DATABASE_URL", "jdbc:postgresql://localhost:5432/code_context_test");
        var user = System.getenv().getOrDefault("DATABASE_USER", "code_context");
        var pass = System.getenv().getOrDefault("DATABASE_PASSWORD", "integration_test_password");
        var admin = new JdbcTemplate(new DriverManagerDataSource(url, user, pass));
        assertTrue(admin.queryForObject("SELECT current_database()", String.class).endsWith("_test"));
        for (String extension : List.of("vector", "pgcrypto", "pg_trgm"))
            admin.execute("CREATE EXTENSION IF NOT EXISTS " + extension + " WITH SCHEMA public");
        var schema = "mixed_" + UUID.randomUUID().toString().replace("-", "");
        admin.execute("CREATE SCHEMA " + schema);
        try {
            var ds = new DriverManagerDataSource(url + (url.contains("?") ? "&" : "?") + "currentSchema=" + schema + ",public", user, pass);
            Flyway.configure().dataSource(ds).schemas(schema).defaultSchema(schema)
                    .placeholders(Map.of("vectorDimensions", "1024")).load().migrate();
            var jdbc = new JdbcTemplate(ds);
            var graph = new MixedGraphTraversal(jdbc);
            var a = repo(jdbc, "alpha");
            var b = repo(jdbc, "beta");
            var c = repo(jdbc, "gamma");
            long export = contract(jdbc, a, "EXPORT", "route", "shared");
            long imported = contract(jdbc, b, "IMPORT", "route", "shared");
            long next = contract(jdbc, b, "EXPORT", "event", "shared");
            long consumer = contract(jdbc, c, "IMPORT", "event", "sink");
            contract(jdbc, c, "IMPORT", "route", "unbound");
            for (long[] link : List.of(new long[]{export, imported}, new long[]{next, consumer}))
                jdbc.update("INSERT INTO contract_links(provider_contract,consumer_contract,confidence) VALUES(?,?,0.4)", link[0], link[1]);

            long callerNode=node(jdbc,a,"EntryNode");
            long bridge=node(jdbc,a,"PivotNode");
            long calleeNode=node(jdbc,a,"ExitNode");
            long foreignNode=node(jdbc,b,"Foreign");
            for(long[] pair:List.of(new long[]{callerNode,bridge},new long[]{bridge,calleeNode},new long[]{bridge,foreignNode}))
                jdbc.update("INSERT INTO code_edges(generation_id,source_node,target_node,edge_type,confidence) VALUES(?,?,?,'CALLS',1)",
                        a.generation,pair[0],pair[1]);
            var aRecord=new com.wynk.codecontext.repo.RepositoryStore(jdbc).find("fixture","alpha").orElseThrow();
            var direct=new GraphQueries(jdbc);
            assertEquals(List.of("EntryNode"),direct.neighborRows(aRecord,a.generation,"PivotNode",MixedGraphTraversal.Direction.INBOUND)
                    .stream().map(row->row.get("from_symbol")).toList());
            assertEquals(List.of("ExitNode"),direct.neighborRows(aRecord,a.generation,"PivotNode",MixedGraphTraversal.Direction.OUTBOUND)
                    .stream().map(row->row.get("to_symbol")).toList());

            // The MCP entry point binds graph SQL to one connection for the duration of each tool request.
            var tx=new org.springframework.transaction.support.TransactionTemplate(
                    new org.springframework.jdbc.datasource.DataSourceTransactionManager(ds));
            tx.executeWithoutResult(status -> {
                var out = graph.traverse("readers", a.id, a.generation, a.sha, "route", MixedGraphTraversal.Direction.OUTBOUND, 2);
                assertEquals(List.of(List.of("shared","shared"), List.of("shared","shared","sink")),
                        out.paths().stream().map(MixedGraphTraversal.Path::symbols).toList());
                var chain = out.paths().getLast().hops();
                assertEquals(List.of(b.generation,c.generation), chain.stream().map(MixedGraphTraversal.Edge::generationId).toList());
                assertEquals(0.4, chain.getFirst().confidence(), 1e-6);
                var in = graph.traverse("readers", c.id, c.generation, c.sha, "sink", MixedGraphTraversal.Direction.INBOUND, 2);
                assertEquals(List.of(a.generation), in.paths().stream().filter(p -> p.hops().size()==2)
                        .map(p -> p.hops().getLast().generationId()).toList());

                var caller = deployment(jdbc, a, "caller");
                var callee = deployment(jdbc, b, "callee");
                jdbc.update("""
                    INSERT INTO runtime_observations(id,source_deployment,destination_deployment,kind,destination,http_method,
                        window_start,window_end,event_count,evidence_key)
                    VALUES(?,?,?,'HTTP_ROUTE','/orders','POST',now()-interval '2 minutes',now()-interval '1 minute',5,'verified-route')
                    """,UUID.randomUUID(),caller,callee);
                var traffic = graph.traverse("readers",a.id,a.generation,a.sha,"caller",MixedGraphTraversal.Direction.OUTBOUND,1);
                assertEquals(1,traffic.paths().size());
                assertEquals("COMPLETE",traffic.completeness());
                assertTrue(traffic.depthBoundReached());
                var route=traffic.paths().getFirst().hops().getFirst();
                assertEquals("RUNTIME_HTTP_ROUTE",route.edgeType());
                assertEquals(b.generation,route.generationId());
                assertTrue(route.evidence().contains("verified-route"));
                var reverse = graph.traverse("readers",b.id,b.generation,b.sha,"callee",MixedGraphTraversal.Direction.INBOUND,1);
                assertEquals(a.generation, reverse.paths().getFirst().hops().getFirst().generationId());
                jdbc.update("DELETE FROM team_repository_access WHERE repository_id=?", b.id);
                assertTrue(graph.traverse("readers", a.id, a.generation, a.sha, "route", MixedGraphTraversal.Direction.BOTH, 3).paths().isEmpty());
                assertTrue(graph.traverse("readers", b.id, b.generation, b.sha, "shared", MixedGraphTraversal.Direction.BOTH, 3).paths().isEmpty());
            });
        } finally {
            admin.execute("DROP SCHEMA " + schema + " CASCADE");
        }
    }

    private record Repo(UUID id, UUID generation, String sha) {}

    private Repo repo(JdbcTemplate jdbc, String name) {
        UUID id = jdbc.queryForObject("INSERT INTO repositories(owner,name,clone_url,team,mirror_path) VALUES('fixture',?,'','readers','') RETURNING id", UUID.class, name);
        jdbc.update("INSERT INTO team_repository_access(repository_id,team) VALUES(?,'readers') ON CONFLICT DO NOTHING", id);
        var sha = "d".repeat(40);
        UUID gen = jdbc.queryForObject("INSERT INTO index_generations(repository_id,generation,commit_sha,published,repository_revision) VALUES(?,1,?,true,1) RETURNING id", UUID.class,id,sha);
        return new Repo(id, gen, sha);
    }

    private long node(JdbcTemplate jdbc,Repo repo,String name) {
        return jdbc.queryForObject("""
            INSERT INTO code_nodes(generation_id,node_type,symbol,qualified_name,file_path,start_line,end_line)
            VALUES(?,'METHOD',?,?,'Calls.java',1,2) RETURNING id
            """,Long.class,repo.generation,name,name);
    }

    private UUID deployment(JdbcTemplate jdbc, Repo repo, String service) {
        UUID deployment=UUID.randomUUID();
        jdbc.update("""
            INSERT INTO deployments(id,repository_id,repository_revision,service,environment,commit_sha,artifact_digest,started_at)
            VALUES(?,?,1,?,'staging',?,?,now()-interval '1 hour')
            """,deployment,repo.id,service,repo.sha,"sha256:"+"a".repeat(64));
        return deployment;
    }

    private long contract(JdbcTemplate jdbc, Repo repo, String role, String key, String symbol) {
        return jdbc.queryForObject("""
                INSERT INTO contracts(generation_id,contract_type,canonical_key,role,symbol,file_path,line,evidence,confidence,content_hash)
                VALUES(?,'REST',?,?,?,'Routes.java',4,'fixture',0.9,'hash') RETURNING id
                """, Long.class,repo.generation,key,role,symbol);
    }
}
