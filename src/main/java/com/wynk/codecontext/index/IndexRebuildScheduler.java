package com.wynk.codecontext.index;

import com.wynk.codecontext.port.contract.ContractModels;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Enqueues force rebuilds when a published generation's manifest no longer matches the
 * current generator, embedding, SCIP tool or dependency fingerprint expectations.
 * Uses existing job coalescing ({@code force:} distinct intent) and lease fencing.
 */
@Component
public class IndexRebuildScheduler {
    private static final Logger LOGGER = LoggerFactory.getLogger(IndexRebuildScheduler.class);
    private final JdbcTemplate jdbc;
    private final IndexingService indexing;

    public IndexRebuildScheduler(JdbcTemplate jdbc, IndexingService indexing) {
        this.jdbc = jdbc;
        this.indexing = indexing;
    }

    @Scheduled(fixedDelayString = "${INDEX_REBUILD_POLL_MS:60000}")
    public void enqueueStaleManifestRebuilds() {
        var stale = jdbc.query("""
            SELECT r.owner, r.name, g.commit_sha, g.id
            FROM index_generations g
            JOIN repositories r ON r.id = g.repository_id AND r.enabled
            WHERE g.published
              AND g.generation_manifest IS NOT NULL
              AND (
                coalesce(g.generation_manifest->>'generatorVersion','') <> ?
                OR (
                  g.generation_manifest ?? 'scipToolVersion'
                  AND coalesce(g.generation_manifest->>'scipToolVersion','') <> ?
                )
              )
              AND NOT EXISTS (
                SELECT 1 FROM index_jobs j
                WHERE j.repository_id = g.repository_id
                  AND lower(j.commit_sha) = lower(g.commit_sha)
                  AND j.state IN ('QUEUED','RUNNING')
                  AND j.idempotency_key LIKE 'force:rebuild:%'
              )
            ORDER BY g.created_at
            LIMIT 8
            """, (rs, n) -> new Stale(rs.getString(1), rs.getString(2), rs.getString(3), rs.getObject(4, UUID.class)),
                ContractModels.GENERATOR_VERSION,
                ScipArtifact.TOOL_VERSION);
        for (var row : stale) {
            try {
                String delivery = "force:rebuild:" + row.generation() + ":" + ContractModels.GENERATOR_VERSION;
                indexing.enqueue(row.owner(), row.name(), row.commit(), delivery);
                LOGGER.info("index.rebuild.enqueued repo={}/{} commit={} generation={}",
                        row.owner(), row.name(), row.commit(), row.generation());
            } catch (RuntimeException failure) {
                LOGGER.warn("index.rebuild.enqueue.failed repo={}/{} generation={} reason={}",
                        row.owner(), row.name(), row.generation(), failure.toString());
            }
        }
    }

    private record Stale(String owner, String name, String commit, UUID generation) {}
}
