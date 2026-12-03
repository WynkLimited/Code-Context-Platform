package com.wynk.codecontext.index;

import com.wynk.codecontext.model.RepositoryRecord;
import com.wynk.codecontext.ops.PlatformMetrics;
import com.wynk.codecontext.search.ZoektIndexer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

/** Deletes only unreferenced history; PostgreSQL owns the durable external-cleanup queue. */
@Service
public class GenerationRetentionService {
    private static final String PROTECTED = """
                      AND NOT EXISTS(SELECT 1 FROM index_jobs j WHERE j.repository_id=g.repository_id AND j.state IN ('QUEUED','RUNNING'))
                      AND NOT EXISTS(SELECT 1 FROM index_jobs legacy WHERE legacy.repository_id=g.repository_id
                        AND legacy.generation_provenance_unverified AND legacy.generation_id IS NULL AND legacy.state='SUCCEEDED'
                        AND g.created_at<=legacy.updated_at
                        AND (legacy.commit_sha=g.commit_sha OR legacy.commit_sha !~ '^[0-9a-fA-F]{40}$'))
                      AND g.id NOT IN (
                        SELECT h.id FROM index_generations h WHERE h.repository_id=g.repository_id AND NOT h.isolated_snapshot
                        AND EXISTS(SELECT 1 FROM index_jobs j WHERE j.repository_id=h.repository_id AND j.generation_id=h.id AND j.commit_sha=h.commit_sha AND j.state='SUCCEEDED')
                        ORDER BY h.generation DESC LIMIT 2)
                      AND g.id NOT IN (
                        SELECT tip.id FROM index_generations tip WHERE tip.repository_id=g.repository_id AND tip.text_ready
                        ORDER BY tip.generation DESC LIMIT 2)
                      AND NOT EXISTS(SELECT 1 FROM snapshot_git_references ref JOIN repositories r ON r.id=ref.repository_id
                        AND r.enabled AND r.configuration_revision=ref.repository_revision
                        WHERE ref.repository_id=g.repository_id AND ref.repository_revision=g.repository_revision AND ref.commit_sha=g.commit_sha
                          AND NOT EXISTS(SELECT 1 FROM index_generations newer WHERE newer.repository_id=g.repository_id
                            AND newer.repository_revision=g.repository_revision AND newer.commit_sha=g.commit_sha
                            AND newer.generation>g.generation AND newer.snapshot_ready))
                      AND NOT EXISTS(SELECT 1 FROM snapshot_pull_requests pr JOIN repositories r ON r.id=pr.repository_id
                          AND r.enabled AND r.configuration_revision=pr.repository_revision
                        WHERE pr.repository_id=g.repository_id AND pr.repository_revision=g.repository_revision
                          AND pr.state IN ('OPEN','AMBIGUOUS') AND g.commit_sha IN (pr.base_commit,pr.head_commit,pr.merge_base))
                      AND NOT EXISTS(SELECT 1 FROM deployments d JOIN repositories r ON r.id=d.repository_id
                        AND r.enabled AND r.configuration_revision=d.repository_revision
                        WHERE d.repository_id=g.repository_id AND d.repository_revision=g.repository_revision
                          AND d.commit_sha=g.commit_sha
                          AND (d.ended_at IS NULL OR EXISTS(SELECT 1 FROM runtime_observations o
                            WHERE o.source_deployment=d.id OR o.destination_deployment=d.id)))
                      AND NOT EXISTS(SELECT 1 FROM cross_repo_impact_analyses a WHERE a.before_generation_id=g.id OR a.after_generation_id=g.id)
                      AND NOT EXISTS(SELECT 1 FROM contract_refresh_jobs f WHERE f.origin_generation_id=g.id)
                      AND NOT EXISTS(SELECT 1 FROM contracts c JOIN contract_links l ON l.provider_contract=c.id OR l.consumer_contract=c.id WHERE c.generation_id=g.id)
            """;
    private final JdbcTemplate jdbc;
    private final RepositoryIndexLeaseManager leases;
    private final ZoektIndexer zoekt;
    private final TransactionTemplate transactions;
    private final int days;
    private final int batch;
    private final GraphifyWorkspaceStore graphifyWorkspaces;
    private final PlatformMetrics metrics;

    public GenerationRetentionService(JdbcTemplate jdbc, RepositoryIndexLeaseManager leases, ZoektIndexer zoekt,
                                      PlatformTransactionManager tx,
                                      @Value("${GENERATION_RETENTION_DAYS:30}") int days,
                                      @Value("${GENERATION_GC_BATCH_SIZE:10}") int batch,GraphifyWorkspaceStore graphifyWorkspaces) {
        this(jdbc,leases,zoekt,tx,days,batch,graphifyWorkspaces,new PlatformMetrics(new SimpleMeterRegistry()));
    }

    @org.springframework.beans.factory.annotation.Autowired
    public GenerationRetentionService(JdbcTemplate jdbc, RepositoryIndexLeaseManager leases, ZoektIndexer zoekt,
                                      PlatformTransactionManager tx,
                                      @Value("${GENERATION_RETENTION_DAYS:30}") int days,
                                      @Value("${GENERATION_GC_BATCH_SIZE:10}") int batch,GraphifyWorkspaceStore graphifyWorkspaces,
                                      PlatformMetrics metrics) {
        if (days < 1 || batch < 1 || batch > 100) throw new IllegalArgumentException("invalid generation retention policy");
        this.jdbc=jdbc; this.leases=leases; this.zoekt=zoekt;
        this.transactions=new TransactionTemplate(tx); this.days=days; this.batch=batch;
        this.graphifyWorkspaces=graphifyWorkspaces;
        this.metrics=metrics;
    }

    @Scheduled(fixedDelayString="${GENERATION_GC_POLL_MS:60000}", initialDelayString="${GENERATION_GC_POLL_MS:60000}")
    public void poll() {
        var candidates=jdbc.query("SELECT g.id,g.repository_id FROM index_generations g WHERE NOT g.published AND g.created_at<now()-(? * interval '1 day') " + PROTECTED + " ORDER BY g.created_at LIMIT ?",
                (rs,n)->new Candidate(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class)),days,batch);
        for(var candidate:candidates) collect(candidate.generation,candidate.repository);
        jdbc.update("""
            DELETE FROM runtime_observations WHERE id IN (
                SELECT id FROM runtime_observations WHERE window_end<now()-(? * interval '1 day')
                ORDER BY window_end,id LIMIT ?
            )
            """,days,batch*10);
        reconcileOrphanedShards();
        for(int i=0;i<batch;i++) if(!cleanOne()) break;
    }

    boolean collect(UUID generation, UUID repository) {
        try {
            return Boolean.TRUE.equals(transactions.execute(status->{
                // Fail fast when another owner already fences the lease row (INSERT ON CONFLICT blocks on FOR UPDATE).
                jdbc.execute("SET LOCAL lock_timeout='250ms'");
                var claim=leases.tryAcquire(repository,UUID.randomUUID());
                if(claim.isEmpty()) return false;
                try(var lease=claim.get()) {
                    lease.fenceTransaction();
                    // Serialize disable/re-onboard and FK insertion of new jobs with the eligibility check.
                    jdbc.query("SELECT id FROM repositories WHERE id=? FOR UPDATE",(rs,n)->rs.getObject(1,UUID.class),repository);
                    var eligible=jdbc.query("""
                        SELECT g.id,r.owner,r.name FROM index_generations g JOIN repositories r ON r.id=g.repository_id
                        WHERE g.id=? AND g.repository_id=? AND NOT g.published
                          AND g.created_at<now()-(? * interval '1 day')
                        """ + PROTECTED + " FOR UPDATE OF g",(rs,n)->new String[]{rs.getString("owner"),rs.getString("name")},generation,repository,days);
                    if(eligible.isEmpty()) return false;
                    var identity=eligible.get(0);
                    jdbc.update("INSERT INTO generation_cleanup_outbox(generation_id,repository_id,owner,name) VALUES(?,?,?,?) ON CONFLICT DO NOTHING",generation,repository,identity[0],identity[1]);
                    // Derived graph, contract, semantic and vector records use ON DELETE CASCADE.
                    jdbc.update("DELETE FROM index_generations WHERE id=?",generation);
                    return true;
                }
            }));
        } catch(org.springframework.dao.DataAccessException locked) {
            return false;
        }
    }

    public boolean cleanOne() {
        return Boolean.TRUE.equals(transactions.execute(status->{
            var work=jdbc.query("SELECT generation_id,repository_id,owner,name FROM generation_cleanup_outbox WHERE state='QUEUED' AND available_at<=now() ORDER BY available_at FOR UPDATE SKIP LOCKED LIMIT 1",
                    (rs,n)->new Cleanup(rs.getObject(1,UUID.class),new RepositoryRecord(rs.getObject(2,UUID.class),rs.getString(3),rs.getString(4),"","","","","")));
            if(work.isEmpty()) return false;
            var item=work.get(0);
            try {
                zoekt.removeGeneration(item.repository,item.generation);
                graphifyWorkspaces.remove(item.repository.id(),item.generation);
                jdbc.update("UPDATE generation_cleanup_outbox SET state='DONE',error=NULL,updated_at=now() WHERE generation_id=?",item.generation);
            } catch(Exception failure) {
                // A worker crash rolls back this transaction; removal is safe to repeat for the exact generation UUID.
                Integer attempt=jdbc.queryForObject("SELECT attempt FROM generation_cleanup_outbox WHERE generation_id=?",Integer.class,item.generation);
                jdbc.update("UPDATE generation_cleanup_outbox SET attempt=attempt+1,state=CASE WHEN attempt+1>=10 THEN 'FAILED' ELSE 'QUEUED' END,available_at=now()+interval '5 minutes',error=?,updated_at=now() WHERE generation_id=?",
                        failure.getClass().getSimpleName(),item.generation);
                if(attempt!=null&&attempt+1>=10)metrics.cleanupFailed();
            }
            return true;
        }));
    }

    /**
     * Enqueues Zoekt cleanup for shards observed on disk whose generation rows are absent from PostgreSQL
     * and not already tracked as durable cleanup work.
     */
    public int reconcileOrphanedShards() {
        List<ZoektIndexer.IndexedGeneration> observed;
        try { observed=zoekt.listIndexedGenerations(); }
        catch(Exception failure) { return 0; }
        int enqueued=0;
        for(var shard:observed) {
            Boolean present=jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM index_generations WHERE id=?)",Boolean.class,shard.generation());
            if(Boolean.TRUE.equals(present)) continue;
            Boolean tracked=jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM generation_cleanup_outbox WHERE generation_id=?)",Boolean.class,shard.generation());
            if(Boolean.TRUE.equals(tracked)) continue;
            // repository_id is informational after purge; use nil UUID when the row is already gone.
            UUID repository=jdbc.query("SELECT id FROM repositories WHERE owner=? AND name=?",(rs,n)->rs.getObject(1,UUID.class),shard.owner(),shard.name())
                    .stream().findFirst().orElse(new UUID(0,0));
            enqueued+=jdbc.update("INSERT INTO generation_cleanup_outbox(generation_id,repository_id,owner,name) VALUES(?,?,?,?) ON CONFLICT DO NOTHING",
                    shard.generation(),repository,shard.owner(),shard.name());
        }
        return enqueued;
    }

    public void removeRepositoryMetadata(UUID repositoryId) {
        try { zoekt.removeRepositoryMetadata(repositoryId); }
        catch(Exception ignored) { /* metadata removal is best-effort after durable outbox insert */ }
    }

    private record Candidate(UUID generation,UUID repository) {}
    private record Cleanup(UUID generation,RepositoryRecord repository) {}
}
