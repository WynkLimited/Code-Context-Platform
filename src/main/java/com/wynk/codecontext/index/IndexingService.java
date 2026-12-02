package com.wynk.codecontext.index;

import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.wynk.codecontext.config.CodeContextProperties;
import com.wynk.codecontext.model.RepositoryRecord;
import com.wynk.codecontext.port.contract.ContractIndexBuilder;
import com.wynk.codecontext.port.contract.ContractModels;
import com.wynk.codecontext.port.contract.PostgresContractIndexStore;
import com.wynk.codecontext.port.contract.RepositoryContext;
import com.wynk.codecontext.port.contract.graph.GraphSymbolBinder;
import tools.jackson.databind.json.JsonMapper;
import com.wynk.codecontext.repo.GitRepositoryManager;
import com.wynk.codecontext.repo.RepositoryStore;
import com.wynk.codecontext.search.ZoektIndexer;
import com.wynk.codecontext.ops.PlatformMetrics;
import com.wynk.codecontext.security.AuditRedaction;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import jakarta.annotation.PreDestroy;

import java.nio.charset.StandardCharsets;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.sql.SQLException;
import java.time.Instant;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class IndexingService {
    private static final Logger LOGGER = LoggerFactory.getLogger(IndexingService.class);
    private static final Pattern KAFKA_PRODUCER = Pattern.compile("(?:\\.send|\\.sendAsync)\\s*\\(\\s*[\"']([A-Za-z0-9._-]{2,150})[\"']");
    private static final Pattern KAFKA_CONSUMER = Pattern.compile("@KafkaListener\\s*\\([^)]{0,1000}?topics?\\s*=\\s*(?:\\{\\s*)?[\"']([A-Za-z0-9._-]{2,150})[\"']");
    private static final Pattern ROUTE = Pattern.compile("@(Get|Post|Put|Delete|Patch|Request)Mapping\\s*\\(\\s*(?:value\\s*=\\s*)?[\"']([^\"']+)");
    private static final Pattern REST_CLIENT = Pattern.compile("\\.(getForObject|getForEntity|postForObject|postForEntity|put|delete|exchange)\\s*\\(\\s*[\"']([^\"']+)[\"']");
    private static final Pattern WEBCLIENT_URI = Pattern.compile("\\.uri\\(\\s*[\"']([^\"']+)[\"']");
    private static final Pattern IMPORT = Pattern.compile("(?m)^\\s*import\\s+([A-Za-z_$][\\w$]*(?:\\.[A-Za-z_$][\\w$]*)+)\\s*;?");
    @org.springframework.beans.factory.annotation.Value("${code-context.scip-inbox:}")
    private String scipInbox;
    @org.springframework.beans.factory.annotation.Value("${code-context.kotlin-compiler-isolation:process}")
    private String kotlinCompilerIsolation="process";

    private final JdbcTemplate jdbc; private final RepositoryStore repos; private final GitRepositoryManager git;
    private final CodeContextProperties props; private final EmbeddingModel embeddings; private final ZoektIndexer zoekt;
    private final GraphifyIndexer graphify; private final TransactionTemplate transactions;
    private final ContractIndexBuilder contractIndexBuilder; private final JsonMapper objectMapper; private final GraphSymbolBinder graphSymbolBinder; private final ConsumerContractIndexRefresher contractRefresher; private final PostgresContractIndexStore contractIndexes;
    private final MavenClasspathResolver mavenClasspathResolver = new MavenClasspathResolver();
    private final RepositoryIndexLeaseManager repositoryLeases;
    private final PlatformMetrics metrics;
    private final java.util.concurrent.ThreadPoolExecutor workers;private final java.util.concurrent.Semaphore slots;
    private ScipGenerationCoordinator scipGeneration;
    public IndexingService(JdbcTemplate j, RepositoryStore r, GitRepositoryManager g, CodeContextProperties p, EmbeddingModel e, ZoektIndexer zoekt,GraphifyIndexer graphify,org.springframework.transaction.PlatformTransactionManager tx, ContractIndexBuilder contractIndexBuilder, JsonMapper objectMapper, GraphSymbolBinder graphSymbolBinder, ConsumerContractIndexRefresher contractRefresher, PostgresContractIndexStore contractIndexes, RepositoryIndexLeaseManager repositoryLeases) {
        this(j,r,g,p,e,zoekt,graphify,tx,contractIndexBuilder,objectMapper,graphSymbolBinder,contractRefresher,contractIndexes,repositoryLeases,new PlatformMetrics(new SimpleMeterRegistry()));
    }
    @Autowired
    public IndexingService(JdbcTemplate j, RepositoryStore r, GitRepositoryManager g, CodeContextProperties p, EmbeddingModel e, ZoektIndexer zoekt,GraphifyIndexer graphify,org.springframework.transaction.PlatformTransactionManager tx, ContractIndexBuilder contractIndexBuilder, JsonMapper objectMapper, GraphSymbolBinder graphSymbolBinder, ConsumerContractIndexRefresher contractRefresher, PostgresContractIndexStore contractIndexes, RepositoryIndexLeaseManager repositoryLeases, PlatformMetrics metrics) { jdbc=j;repos=r;git=g;props=p;embeddings=e;this.zoekt=zoekt;this.graphify=graphify;this.transactions=new TransactionTemplate(tx);this.contractIndexBuilder=contractIndexBuilder;this.objectMapper=objectMapper;this.graphSymbolBinder=graphSymbolBinder;this.contractRefresher=contractRefresher;this.contractIndexes=contractIndexes;this.repositoryLeases=repositoryLeases;this.metrics=metrics;int n=Math.max(1,Math.min(16,p.maxIndexConcurrency()));this.slots=new java.util.concurrent.Semaphore(n);this.workers=new java.util.concurrent.ThreadPoolExecutor(n,n,0,java.util.concurrent.TimeUnit.MILLISECONDS,new java.util.concurrent.ArrayBlockingQueue<>(n),workerFactory->{Thread t=new Thread(workerFactory,"code-context-indexer");t.setDaemon(true);return t;}); }

    @Autowired(required=false)
    void setScipGeneration(ScipGenerationCoordinator scipGeneration) {
        this.scipGeneration=scipGeneration;
    }

    @Scheduled(fixedDelayString="${INDEX_POLL_MS:1500}")
    public void poll() {
        int expired=jdbc.update("UPDATE index_jobs SET state=CASE WHEN attempt>=3 THEN 'FAILED' ELSE 'QUEUED' END,error='worker lease expired',updated_at=now() WHERE state='RUNNING' AND updated_at < now() - interval '10 minutes'");
        metrics.leaseExpired(expired);
        while(slots.tryAcquire()) {
            List<UUID> ids=jdbc.query("""
WITH candidate AS (SELECT j.id FROM index_jobs j JOIN repositories r ON r.id=j.repository_id
              WHERE j.state='QUEUED' AND j.available_at<=now() AND r.enabled
                AND NOT EXISTS(SELECT 1 FROM repository_lifecycle_work w WHERE w.repository_id=j.repository_id AND w.state<>'DONE')
              ORDER BY j.available_at,j.created_at FOR UPDATE OF j SKIP LOCKED LIMIT 1)
              UPDATE index_jobs SET state='RUNNING',attempt=attempt+1,updated_at=now() WHERE id=(SELECT id FROM candidate) RETURNING id""",(rs,n)->rs.getObject(1,UUID.class));
            if(ids.isEmpty()){slots.release();break;}
            metrics.indexClaimed();
            try{workers.execute(()->{try{process(ids.get(0));}finally{slots.release();}});}catch(RuntimeException ex){slots.release();jdbc.update("UPDATE index_jobs SET state='QUEUED',error='worker queue unavailable',updated_at=now() WHERE id=?",ids.get(0));}
        }
    }
    public UUID enqueue(String owner,String name,String sha,String delivery) {
        RepositoryRecord repo=repos.find(owner,name).orElseThrow();
        String key=(delivery==null||delivery.isBlank()?repo.id()+":"+sha:delivery);
        UUID job=jdbc.queryForObject("INSERT INTO index_jobs(repository_id,commit_sha,requested_commit_sha,idempotency_key,state) VALUES(?,?,?,?,'QUEUED') ON CONFLICT(idempotency_key) DO UPDATE SET idempotency_key=excluded.idempotency_key RETURNING id",(rs,n)->rs.getObject(1,UUID.class),repo.id(),sha,sha,key);
        requestScip(repo.id(),sha,job);
        return job;
    }
    public UUID enqueueSnapshot(UUID repositoryId, String commit) {
        if (!org.eclipse.jgit.lib.ObjectId.isId(commit)) {
            throw new IllegalArgumentException("an exact 40-character Git commit is required");
        }
        String sha = commit.toLowerCase(java.util.Locale.ROOT);
        UUID job=jdbc.queryForObject("""
            INSERT INTO index_jobs(repository_id,commit_sha,requested_commit_sha,idempotency_key,state,isolated_snapshot)
            VALUES(?,?,?,?,'QUEUED',true) RETURNING id
            """, UUID.class, repositoryId, sha, sha, "snapshot:" + UUID.randomUUID());
        requestScip(repositoryId,sha,job);
        return job;
    }

    public UUID enqueuePullSnapshot(UUID repository,String commit,long pullNumber,String eventKey) {
        UUID job=jdbc.queryForObject("""
            INSERT INTO index_jobs(repository_id,commit_sha,requested_commit_sha,idempotency_key,state,isolated_snapshot,requested_pull_number)
            VALUES(?,?,?,?,'QUEUED',true,?)
            ON CONFLICT(idempotency_key) DO UPDATE SET idempotency_key=excluded.idempotency_key RETURNING id
            """,UUID.class,repository,commit,commit,eventKey,pullNumber);
        requestScip(repository,commit,job);
        return job;
    }

    public UUID enqueueReference(UUID repository, String ref, String requestCommit, UUID delivery) {
        if (!GitRepositoryManager.isSnapshotRef(ref)) throw new IllegalArgumentException("invalid snapshot reference");
        UUID job=jdbc.queryForObject("""
            INSERT INTO index_jobs(repository_id,commit_sha,requested_commit_sha,idempotency_key,state,isolated_snapshot,requested_ref)
            VALUES(?,?,?,?,'QUEUED',true,?)
            ON CONFLICT(idempotency_key) DO UPDATE SET idempotency_key=excluded.idempotency_key RETURNING id
            """,UUID.class,repository,requestCommit,requestCommit,delivery.toString(),ref);
        requestScip(repository,requestCommit,job);
        return job;
    }

    private void requestScip(UUID repository,String commit,UUID job) {
        if(scipGeneration==null||commit==null||!commit.matches("[0-9a-fA-F]{40}"))return;
        scipGeneration.request(repository,commit.toLowerCase(java.util.Locale.ROOT),job);
    }

    public UUID enqueueConfigurationChange(UUID repository,long revision) {
        return jdbc.queryForObject("""
            INSERT INTO index_jobs(repository_id,commit_sha,requested_commit_sha,idempotency_key,state)
            SELECT id,'HEAD','HEAD',?,'QUEUED' FROM repositories WHERE id=? AND configuration_revision=?
            ON CONFLICT(idempotency_key) DO UPDATE SET idempotency_key=excluded.idempotency_key RETURNING id
            """,UUID.class,"configuration:"+repository+":"+revision,repository,revision);
    }
    private void process(UUID jobId) {
        Job job=jdbc.queryForObject("SELECT repository_id,requested_commit_sha,attempt,isolated_snapshot,requested_ref,requested_pull_number FROM index_jobs WHERE id=?",(rs,n)->new Job(rs.getObject(1,UUID.class),rs.getString(2),rs.getInt(3),rs.getBoolean(4),rs.getString(5),rs.getObject(6,Long.class)),jobId);
        try(var context=com.wynk.codecontext.ops.IndexingLogContext.open(jobId,job.repositoryId,job.attempt)) {
            long started=System.nanoTime();
            LOGGER.info("index.job.dispatch.started");
            try {processAttempt(jobId,job);}
            finally {LOGGER.info("index.job.dispatch.finished elapsedMs={}",(System.nanoTime()-started)/1_000_000);}
        }
    }
    private void processAttempt(UUID jobId,Job job) {
        RepositoryIndexLeaseManager.Lease lease;
        try {
            var claimed=repositoryLeases.tryAcquire(job.repositoryId,jobId);
            if(claimed.isEmpty()) {
                jdbc.update("UPDATE index_jobs SET state='QUEUED',attempt=greatest(0,attempt-1),error='repository is already being indexed',available_at=now()+interval '2 seconds',updated_at=now() WHERE id=? AND state='RUNNING' AND attempt=?",jobId,job.attempt);
                return;
            }
            lease=claimed.get();
        } catch(RuntimeException failure) {
            retryJob(jobId,job,failure);
            return;
        }
        try {
            processLocked(jobId,job,lease);
        } finally {
            try { lease.close(); }
            catch(RuntimeException releaseFailure) { LOGGER.warn("repository.index.lease.release.failed repo={} job={} reason={}",job.repositoryId,jobId,AuditRedaction.redact(releaseFailure.toString())); }
        }
    }
    private void processLocked(UUID jobId,Job job,RepositoryIndexLeaseManager.Lease lease) {
        try {
            var snapshots=jdbc.query("SELECT id,owner,name,clone_url,team,default_branch,repository_type,mirror_path,configuration_revision FROM repositories WHERE id=? AND enabled",(rs,n)->new RepositorySnapshot(new RepositoryRecord(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3),rs.getString(4),rs.getString(5),rs.getString(6),rs.getString(7),rs.getString(8)),rs.getLong(9)),job.repositoryId);
            if(snapshots.isEmpty()){jdbc.update("UPDATE index_jobs SET state='FAILED',error='repository disabled',updated_at=now() WHERE id=? AND state='RUNNING' AND attempt=?",jobId,job.attempt);return;}
            var repositorySnapshot=snapshots.getFirst();RepositoryRecord repo=repositorySnapshot.repository();
            if(job.pull!=null) {
                // OPEN revisions may still move; CLOSED merge-result snapshots are fenced to the recorded merge commit.
                var pull=jdbc.queryForList("""
                    SELECT 1 FROM snapshot_pull_requests WHERE repository_id=? AND repository_revision=? AND pull_number=?
                      AND (
                        (state='OPEN' AND ? IN (base_commit,head_commit,merge_base))
                        OR (state='CLOSED' AND merge_result_commit=?)
                      )
                    """,repo.id(),repositorySnapshot.revision(),job.pull,job.sha,job.sha);
                if(pull.isEmpty()) {
                    jdbc.update("""
                        UPDATE index_jobs SET state='FAILED',error='pull request revision superseded',updated_at=now()
                        WHERE id=? AND state='RUNNING' AND attempt=?
                        """,jobId,job.attempt);
                    return;
                }
            }
            var reference=job.ref==null?null:git.syncRef(repo,job.ref);
            Path root=reference==null?git.sync(repo):reference.root();
            if(job.pull!=null) {
                try { git.requireCommit(root,job.sha); }
                catch(java.io.IOException unavailable) { root=git.syncPullRequest(repo,job.pull); }
            }
            String sha=reference!=null?reference.commit():job.isolatedSnapshot?git.requireCommit(root,job.sha):git.head(root);
            lease.assertOwned();
            if(reference!=null) {
                transactions.executeWithoutResult(status -> {
                    lease.fenceTransaction();
                    requireConfiguration(repo.id(),repositorySnapshot.revision());
                    if(sha==null) {
                        jdbc.update("DELETE FROM snapshot_git_references WHERE repository_id=? AND repository_revision=? AND git_ref=?",
                                repo.id(),repositorySnapshot.revision(),job.ref);
                        int changed=jdbc.update("""
                            UPDATE index_jobs SET state='SUCCEEDED',generation_provenance_unverified=false,updated_at=now()
                            WHERE id=? AND state='RUNNING' AND attempt=?
                            """,jobId,job.attempt);
                        if(changed!=1)throw new IllegalStateException("index job attempt ownership changed");
                    } else {
                        upsertRef(repo.id(),repositorySnapshot.revision(),job.ref,sha);
                    }
                });
                if(sha==null)return;
            }
            if (!job.isolatedSnapshot) {
                transactions.executeWithoutResult(status -> {
                    lease.fenceTransaction();
                    requireConfiguration(repo.id(),repositorySnapshot.revision());
                    upsertRef(repo.id(),repositorySnapshot.revision(),"refs/heads/"+repo.defaultBranch(),sha);
                });
            }
            recordActualCommit(jobId,job.attempt,sha);
            com.wynk.codecontext.ops.IndexingLogContext.commit(sha);
            if(job.pull!=null)recordPullMergeBase(repo,repositorySnapshot.revision(),job,root,lease);
            UUID textGeneration=null;
            if(job.isolatedSnapshot&&!Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM index_generations WHERE repository_id=? AND repository_revision=?
                    AND commit_sha=? AND snapshot_ready)
                """,Boolean.class,repo.id(),repositorySnapshot.revision(),sha))) {
                textGeneration=jdbc.query("""
                    SELECT id FROM index_generations WHERE repository_id=? AND repository_revision=?
                      AND commit_sha=? AND isolated_snapshot AND text_ready AND embedding_fingerprint IS NULL
                    ORDER BY generation DESC LIMIT 1
                    """,(rs,n)->rs.getObject(1,UUID.class),repo.id(),repositorySnapshot.revision(),sha)
                        .stream().findFirst().orElse(null);
                if(textGeneration==null) {
                    textGeneration=createGeneration(repo.id(),repositorySnapshot.revision(),sha,true);
                    zoekt.index(repo,root,textGeneration,sha);
                    publishReadiness(repo.id(),repositorySnapshot.revision(),textGeneration,lease,Readiness.TEXT);
                }
            }
            // Corrupt or mismatched inbox artifacts must not fail AST/Kotlin/Graphify indexing.
            ScipArtifact scip=null;
            try {
                scip=ScipArtifact.load(scipInbox,repo.id(),sha,objectMapper);
            } catch(Exception scipFailure) {
                LOGGER.warn("scip.artifact.ignored repository={} commit={} cause={}",
                        repo.key(),sha,AuditRedaction.redact(scipFailure.toString()));
            }
            EmbeddingSpace embeddingSpace=EmbeddingSpace.current(embeddings,props.embeddingDimensions());
            String published=jdbc.query("SELECT commit_sha FROM index_generations WHERE repository_id=? AND published",(rs,n)->rs.getString(1),repo.id()).stream().findFirst().orElse(null);
            String publishedSpace=jdbc.query("SELECT embedding_fingerprint FROM index_generations WHERE repository_id=? AND published",(rs,n)->rs.getString(1),repo.id()).stream().filter(java.util.Objects::nonNull).findFirst().orElse(null);
            if (job.isolatedSnapshot) {
                var existing = contractIndexes.isolatedSnapshot(repo.id(), sha, repositorySnapshot.revision(),
                        embeddingSpace.fingerprint());
                if (existing.isPresent() && matchesScip(existing.get().generationId(),scip) && contractIndexes.freshness(existing.get()) == ContractModels.IndexFreshness.CURRENT) {
                    transactions.execute(status -> {
                        lease.fenceTransaction();
                        requireConfiguration(repo.id(), repositorySnapshot.revision());
                        markSucceeded(jobId, job.attempt, existing.get().generationId());
                        return null;
                    });
                    return;
                }
            }
            if(!job.isolatedSnapshot&&sha.equals(published)&&embeddingSpace.fingerprint().equals(publishedSpace)) {
                var currentIndex=contractIndexes.published(repo.id());
                if(currentIndex.isPresent() && matchesScip(currentIndex.get().generationId(),scip) && contractIndexes.freshness(currentIndex.get())==ContractModels.IndexFreshness.CURRENT) {
                    transactions.execute(status->{lease.fenceTransaction(); requireConfiguration(repo.id(),repositorySnapshot.revision());markSucceeded(jobId,job.attempt,currentIndex.get().generationId()); return null;});return;
                }
            }
            List<GitRepositoryManager.SourceFile> files=git.filesAt(root,sha);
            UUID gen=textGeneration==null?createGeneration(repo.id(),repositorySnapshot.revision(),sha,job.isolatedSnapshot):textGeneration;
            jdbc.update("UPDATE index_generations SET embedding_fingerprint=?,embedding_metadata=?::jsonb WHERE id=?",
                    embeddingSpace.fingerprint(),objectMapper.writeValueAsString(embeddingSpace.metadata()),gen);
            com.wynk.codecontext.ops.IndexingLogContext.generation(gen);
            UUID previous=jdbc.query("SELECT id FROM index_generations WHERE repository_id=? AND published",(rs,n)->rs.getObject(1,UUID.class),repo.id()).stream().findFirst().orElse(null);
            UUID graphifyBaseline=previous;
            if(previous!=null) {
                var cached=contractIndexes.published(repo.id());
                if(cached.isEmpty()||!previous.equals(cached.get().generationId())
                        ||!ContractModels.GENERATOR_VERSION.equals(cached.get().index().generatorVersion())
                        ||!embeddingSpace.fingerprint().equals(publishedSpace))previous=null;
            }
            jdbc.batchUpdate("INSERT INTO generation_files(generation_id,file_path,blob_sha) VALUES(?,?,?)",files,500,(ps,f)->{ps.setObject(1,gen);ps.setString(2,f.path());ps.setString(3,f.blobSha());});
            if(job.isolatedSnapshot&&textGeneration==null) {
                zoekt.index(repo,root,gen,sha);
                publishReadiness(repo.id(),repositorySnapshot.revision(),gen,lease,Readiness.TEXT);
            }
            Map<String,String> oldFiles=previous==null?Map.of():jdbc.query("SELECT file_path,blob_sha FROM generation_files WHERE generation_id=?",rs->{Map<String,String> m=new HashMap<>();while(rs.next())m.put(rs.getString(1),rs.getString(2));return m;},previous);
            for(var f:files) {
                if(!f.blobSha().equals(oldFiles.get(f.path())))indexFile(repo,gen,f,previous,embeddingSpace);
            }
            if(previous!=null)copyUnchangedFiles(previous,gen);
            if(job.isolatedSnapshot) {
                embeddingSpace.requireCurrent(embeddings);
                publishReadiness(repo.id(),repositorySnapshot.revision(),gen,lease,Readiness.EMBEDDINGS);
            }
            if(props.graphify().enabled()) {
                graphify.buildAndPersist(repo,gen,sha,repositorySnapshot.revision(),graphifyBaseline,files);
            }
            var kotlinAbi=buildAndPersistSemanticCallSites(repo,gen,files,sha,previous);
            // Empty module sets yield a single SQL NULL from string_agg; findFirst must tolerate it.
            String dependencyFingerprint=jdbc.query("""
                SELECT string_agg(module_path||':'||coalesce(classpath_fingerprint,''),',' ORDER BY module_path)
                FROM maven_module_classpaths WHERE generation_id=?
                """,(rs,n)->rs.getString(1),gen).stream().filter(java.util.Objects::nonNull).findFirst().orElse(null);
            if(scip!=null) {
                scip.persist(jdbc,repo.id(),gen,sha,files);
                String scipDeps=scip.dependencyFingerprint()==null?dependencyFingerprint:scip.dependencyFingerprint();
                jdbc.update("UPDATE index_generations SET scip_fingerprint=?,scip_dependency_fingerprint=? WHERE id=?",
                        scip.fingerprint(),scipDeps,gen);
                ScipOccurrenceReconciler.reconcile(jdbc,repo.id(),gen,sha);
                if(scipGeneration!=null)scipGeneration.markIngested(repo.id(),sha,scip.fingerprint(),scipDeps);
            } else if(scipGeneration!=null) {
                scipGeneration.request(repo.id(),sha,jobId);
            }
            if(job.isolatedSnapshot)publishReadiness(repo.id(),repositorySnapshot.revision(),gen,lease,Readiness.SYMBOLS);
            buildAndPersistContractIndex(repo,gen,files,sha,kotlinAbi);
            if (!job.isolatedSnapshot) {
                contractRefresher.refreshGeneration(gen);
                zoekt.index(repo, root, gen);
            }
            embeddingSpace.requireCurrent(embeddings);
            // Atomic visibility: previous generation stays published until every stage above succeeds.
            lease.assertOwned();
            transactions.execute(status->{lease.fenceTransaction();requireConfiguration(repo.id(),repositorySnapshot.revision());
                if (job.isolatedSnapshot) {
                    markReadiness(gen,Readiness.CONTRACTS);
                    jdbc.update("UPDATE index_generations SET snapshot_ready=true WHERE id=?", gen);
                } else {
                    jdbc.update("UPDATE index_generations SET published=false WHERE repository_id=?",repo.id());
                    if (jdbc.update("UPDATE index_generations SET published=true WHERE id=?",gen) != 1)
                        throw new IllegalStateException("generation disappeared before publication");
                    for(var capability:Readiness.values())markReadiness(gen,capability);
                    contractRefresher.pruneSupersededRelationships();
                }
                markSucceeded(jobId,job.attempt,gen);return null;});
            if (job.isolatedSnapshot) return;
            List<UUID> obsoleteZoektGenerations=jdbc.query("SELECT id FROM index_generations WHERE repository_id=? AND NOT published AND NOT snapshot_ready AND NOT (isolated_snapshot AND text_ready)",(rs,n)->rs.getObject(1,UUID.class),repo.id());
            for(UUID obsolete:obsoleteZoektGenerations) {
                try { zoekt.removeGeneration(repo,obsolete); }
                catch(Exception cleanupFailure) {
                    LOGGER.warn("Zoekt obsolete generation cleanup failed for repo={} generation={}: {}",repo.key(),obsolete,AuditRedaction.redact(cleanupFailure.toString()));
                }
            }
        } catch(Exception e) {
            String sqlDiagnostics = sqlDiagnosticChain(e);
            if (!sqlDiagnostics.isBlank()) LOGGER.error("Database failure while indexing job {}: {}", jobId, AuditRedaction.redact(sqlDiagnostics));
            else LOGGER.error("index.job.attempt.failed cause={}",e.toString(),e);
            retryJob(jobId,job,e);
        }
    }
    private UUID createGeneration(UUID repository,long revision,String commit,boolean isolated) {
        return jdbc.queryForObject("""
            INSERT INTO index_generations(repository_id,commit_sha,generation,repository_revision,isolated_snapshot)
            SELECT ?,?,coalesce(max(generation),0)+1,?,? FROM index_generations WHERE repository_id=?
            RETURNING id
            """,UUID.class,repository,commit,revision,isolated,repository);
    }

    private boolean matchesScip(UUID generation,ScipArtifact scip) {
        return scip==null||Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT scip_fingerprint=? FROM index_generations WHERE id=?",Boolean.class,scip.fingerprint(),generation));
    }

    private void recordPullMergeBase(RepositoryRecord repo,long revision,Job job,Path root,
                                     RepositoryIndexLeaseManager.Lease lease) throws java.io.IOException {
        var pairs=jdbc.query("""
            SELECT base_commit,head_commit FROM snapshot_pull_requests
            WHERE repository_id=? AND repository_revision=? AND pull_number=? AND state='OPEN'
              AND head_commit=? AND merge_base IS NULL
            """,(rs,n)->new String[]{rs.getString(1),rs.getString(2)},repo.id(),revision,job.pull,job.sha);
        if(pairs.isEmpty())return;
        var pair=pairs.getFirst();
        var bases=git.mergeBases(root,pair[0],pair[1]);
        if(bases.size()!=1)return;
        String mergeBase=bases.getFirst();
        transactions.executeWithoutResult(status -> {
            lease.fenceTransaction();
            requireConfiguration(repo.id(),revision);
            int changed=jdbc.update("""
                UPDATE snapshot_pull_requests SET merge_base=? WHERE repository_id=? AND repository_revision=?
                  AND pull_number=? AND state='OPEN' AND base_commit=? AND head_commit=? AND merge_base IS NULL
                """,mergeBase,repo.id(),revision,job.pull,pair[0],pair[1]);
            if(changed==1&&!mergeBase.equals(pair[0])&&!mergeBase.equals(pair[1])) {
                enqueuePullSnapshot(repo.id(),mergeBase,job.pull,"pull-merge-base:"+repo.id()+":"+revision+":"+job.pull+":"+java.util.UUID.randomUUID());
            }
        });
    }

    private void upsertRef(UUID repository,long revision,String ref,String sha) {
        jdbc.update("""
            INSERT INTO snapshot_git_references(repository_id,repository_revision,git_ref,commit_sha)
            VALUES(?,?,?,?) ON CONFLICT (repository_id,repository_revision,git_ref)
            DO UPDATE SET commit_sha=excluded.commit_sha,updated_at=now()
            """,repository,revision,ref,sha);
    }

    private enum Readiness { TEXT, SYMBOLS, CONTRACTS, EMBEDDINGS }

    private void publishReadiness(UUID repository,long revision,UUID generation,
                                  RepositoryIndexLeaseManager.Lease lease,Readiness capability) {
        transactions.executeWithoutResult(status -> {
            lease.fenceTransaction();
            requireConfiguration(repository,revision);
            markReadiness(generation,capability);
        });
    }

    private void markReadiness(UUID generation,Readiness capability) {
        String column=capability.name().toLowerCase(java.util.Locale.ROOT)+"_ready";
        if(jdbc.update("UPDATE index_generations SET "+column+"=true WHERE id=?",generation)!=1)
            throw new IllegalStateException("generation disappeared before readiness publication");
        jdbc.update("""
            INSERT INTO generation_readiness_events(generation_id,capability) VALUES(?,?)
            ON CONFLICT DO NOTHING
            """,generation,capability.name());
    }

    void recordActualCommit(UUID jobId,int attempt,String commit) {
        if(commit==null||!commit.matches("[0-9a-fA-F]{40}"))throw new IllegalArgumentException("invalid resolved indexing commit");
        int changed=jdbc.update("UPDATE index_jobs SET commit_sha=?,updated_at=now() WHERE id=? AND state='RUNNING' AND attempt=?",commit,jobId,attempt);
        if(changed!=1)throw new IllegalStateException("index job attempt ownership changed before commit capture");
    }
    private void requireConfiguration(UUID repository,long revision) {
        var current=jdbc.query("SELECT configuration_revision FROM repositories WHERE id=? AND enabled FOR SHARE",(rs,n)->rs.getLong(1),repository);
        if(current.isEmpty()||current.getFirst()!=revision)throw new IllegalStateException("repository configuration changed before publication");
    }
    void markSucceeded(UUID jobId,int attempt,UUID generation) {
        java.util.Objects.requireNonNull(generation,"successful indexing requires an exact generation");
        int changed=jdbc.update("""
UPDATE index_jobs job SET state='SUCCEEDED',generation_id=?,generation_provenance_unverified=false,updated_at=now()
WHERE job.id=? AND job.state='RUNNING' AND job.attempt=? AND EXISTS(
 SELECT 1 FROM index_generations g WHERE g.id=? AND g.repository_id=job.repository_id
 AND g.commit_sha=job.commit_sha
 AND ((NOT job.isolated_snapshot AND g.published) OR (job.isolated_snapshot AND g.snapshot_ready)))
""",generation,jobId,attempt,generation);
        if(changed!=1)throw new IllegalStateException("index job attempt ownership changed before publication");
        metrics.indexSucceeded();
    }
    private void retryJob(UUID jobId,Job job,Exception failure) {
        retryAttempt(jobId,job.attempt,failure);
    }
    void retryAttempt(UUID jobId,int attempt,Exception failure) {
        int retryDelay=Math.min(300,5*(1<<Math.max(0,attempt-1)));
        String detail=failure.getMessage();
        if(detail==null||detail.isBlank())detail=failure.toString();
        int changed=jdbc.update("UPDATE index_jobs SET state=CASE WHEN attempt>=3 THEN 'FAILED' ELSE 'QUEUED' END,error=?,available_at=now()+(? * interval '1 second'),updated_at=now() WHERE id=? AND state='RUNNING' AND attempt=?",truncate(AuditRedaction.redact(detail)),retryDelay,jobId,attempt);
        if(changed==1&&attempt>=3) metrics.indexFailed();
    }
    @PreDestroy public void stopWorkers(){workers.shutdownNow();}
    private void copyUnchangedFiles(UUID previous,UUID next) {
        jdbc.update("""
INSERT INTO code_nodes(generation_id,node_type,symbol,qualified_name,file_path,start_line,end_line,language,metadata)
          SELECT ?,old.node_type,old.symbol,old.qualified_name,old.file_path,old.start_line,old.end_line,old.language,old.metadata
          FROM code_nodes old JOIN generation_files prev_file ON prev_file.generation_id=old.generation_id AND prev_file.file_path=old.file_path
          WHERE old.generation_id=? AND NOT jsonb_exists(old.metadata,'id') AND EXISTS(SELECT 1 FROM generation_files nf WHERE nf.generation_id=? AND nf.file_path=old.file_path AND nf.blob_sha=prev_file.blob_sha)""",next,previous,next);
        jdbc.update("""
INSERT INTO code_chunks(generation_id,file_path,symbol,start_line,end_line,content_hash,embedding,content)
          SELECT ?,old.file_path,old.symbol,old.start_line,old.end_line,old.content_hash,old.embedding,old.content FROM code_chunks old
          JOIN generation_files prev_file ON prev_file.generation_id=old.generation_id AND prev_file.file_path=old.file_path
          JOIN generation_files nf ON nf.generation_id=? AND nf.file_path=old.file_path AND nf.blob_sha=prev_file.blob_sha WHERE old.generation_id=?""",next,next,previous);
        jdbc.update("""
INSERT INTO code_edges(generation_id,source_node,target_node,edge_type,evidence,confidence)
          SELECT ?,ns.id,nt.id,e.edge_type,e.evidence,e.confidence FROM code_edges e
          JOIN code_nodes os ON os.id=e.source_node JOIN code_nodes ot ON ot.id=e.target_node
          JOIN code_nodes ns ON ns.generation_id=? AND ns.file_path=os.file_path AND ns.qualified_name=os.qualified_name AND ns.start_line=os.start_line
          JOIN code_nodes nt ON nt.generation_id=? AND nt.file_path=ot.file_path AND nt.qualified_name=ot.qualified_name AND nt.start_line=ot.start_line
          WHERE e.generation_id=? AND NOT jsonb_exists(os.metadata,'id') AND NOT jsonb_exists(ot.metadata,'id') ON CONFLICT DO NOTHING""",next,next,next,previous);
    }
    private void indexFile(RepositoryRecord repo,UUID gen,GitRepositoryManager.SourceFile file,UUID previous,EmbeddingSpace space) throws Exception {
        String ext=file.path().contains(".")?file.path().substring(file.path().lastIndexOf('.')+1):"";
        List<Symbol> symbols=new ArrayList<>();
        if(ext.equals("java")) try {
            var cu=StaticJavaParser.parse(file.content());
            var sourceText=new JavaSourceText(file.content());
            for(var c:cu.findAll(ClassOrInterfaceDeclaration.class)) {
                var text=sourceText.classHeader(c);
                symbols.add(new Symbol("CLASS",c.getNameAsString(),c.getFullyQualifiedName().orElse(c.getNameAsString()),line(c.getBegin()),line(c.getEnd()),text.text(),text.firstLine(),null,text.startOffset(),text.endOffset()));
            }
            for(var m:cu.findAll(MethodDeclaration.class)) {
                var text=sourceText.definition(m);
                symbols.add(new Symbol("METHOD",m.getNameAsString(),m.getSignature().asString(),line(m.getBegin()),line(m.getEnd()),text.text(),text.firstLine(),JavaSourceText.ownerOf(m),text.startOffset(),text.endOffset()));
            }
            for(var c:cu.findAll(com.github.javaparser.ast.body.ConstructorDeclaration.class)) {
                var text=sourceText.definition(c);
                symbols.add(new Symbol("CONSTRUCTOR",c.getNameAsString(),c.getSignature().asString(),line(c.getBegin()),line(c.getEnd()),text.text(),text.firstLine(),JavaSourceText.ownerOf(c),text.startOffset(),text.endOffset()));
            }
        } catch(RuntimeException ignored) { symbols.clear(); /* malformed source falls back to a source-file chunk */ }
        if(!ext.equals("java"))for(var declaration:StructuralSourceChunks.parse(ext,file.content(),file.path())) {
            var source=declaration.source();
            symbols.add(new Symbol(declaration.kind(),declaration.name(),declaration.signature(),source.firstLine(),source.lastLine(),
                    source.text(),source.firstLine(),declaration.owner(),source.startOffset(),source.endOffset()));
        }
        if(symbols.isEmpty()) symbols.add(new Symbol("FILE",file.path(),file.path(),1,Math.max(1,(int)file.content().lines().count()),file.content()));
        for(Symbol symbol:symbols) {
            long node=jdbc.queryForObject("INSERT INTO code_nodes(generation_id,node_type,symbol,qualified_name,file_path,start_line,end_line,language,metadata) VALUES(?,?,?,?,?,?,?,?,jsonb_build_object('blobSha',?)) RETURNING id",Long.class,gen,symbol.type,symbol.name,symbol.qualified,file.path(),symbol.start,symbol.end,ext,file.blobSha());
        }
        // Graph declarations stay independent; only the retrieval/embedding plan is merged.
        var chunkSymbols=new ArrayList<>(symbols.stream().filter(s->s.owner==null).toList());
        var declarations=symbols.stream().filter(s->s.owner!=null).map(s->new TinyChunkGroups.Definition(s.type,s.qualified,s.owner,
                new JavaSourceText.Slice(s.text,s.textStart,s.textStart+(int)s.text.lines().count()-1,s.offsetStart,s.offsetEnd))).toList();
        for(var group:TinyChunkGroups.merge(file.content(),declarations,props.maxChunkChars())) {
            var first=group.members().getFirst();var text=group.source();
            chunkSymbols.add(new Symbol(group.members().size()==1?first.kind():"METHODS",group.signatures(),group.signatures(),
                    text.firstLine(),text.lastLine(),text.text(),text.firstLine(),first.owner(),text.startOffset(),text.endOffset()));
        }
        for(Symbol symbol:chunkSymbols) {
            var chunks=symbol.type.equals("FILE")
                    ?DocumentChunks.split(file.path(),symbol.text,symbol.textStart,props.maxChunkChars()).stream()
                            .map(piece->new Chunk(piece.text(),piece.firstLine(),piece.lastLine())).toList()
                    :split(symbol.text,symbol.textStart,props.maxChunkChars());
            String header="repo: "+repo.key()+" | file: "+file.path()+"\n"+(symbol.owner==null?"":"class: "+symbol.owner+"\n")+symbol.type.toLowerCase()+": "+symbol.qualified+"\n---\n";
            chunks=chunks.stream().flatMap(part->EmbeddingInputChunks.split(part.text,part.start,part.end,header,space.contextTokens()).stream())
                    .map(part->new Chunk(part.text(),part.firstLine(),part.lastLine())).toList();
            for(Chunk part:chunks) {
                String chunk=header+part.text;
                String hash=sha256(chunk);
                if(previous!=null&&jdbc.update("""
INSERT INTO code_chunks(generation_id,file_path,symbol,start_line,end_line,content_hash,embedding,content)
SELECT ?,?,?,?,?,?,old.embedding,? FROM code_chunks old JOIN index_generations g ON g.id=old.generation_id
WHERE old.generation_id=? AND g.repository_id=? AND g.embedding_fingerprint=? AND old.file_path=?
  AND old.content_hash=? AND old.content=? AND old.embedding IS NOT NULL
ON CONFLICT DO NOTHING
""",gen,file.path(),symbol.qualified,part.start,part.end,hash,chunk,previous,repo.id(),space.fingerprint(),file.path(),hash,chunk)==1)continue;
                float[] vector=embeddings.embed(chunk);
                if(vector.length!=props.embeddingDimensions())throw new IllegalStateException("embedding dimension mismatch: expected "+props.embeddingDimensions()+" got "+vector.length);
                jdbc.update("INSERT INTO code_chunks(generation_id,file_path,symbol,start_line,end_line,content_hash,embedding,content) VALUES(?,?,?,?,?,?,?::vector,?) ON CONFLICT DO NOTHING",gen,file.path(),symbol.qualified,part.start,part.end,hash,vectorLiteral(vector),chunk);
            }
        }
    }

    /** Resolve against source roots and Maven descriptors materialized from this immutable Git
     * commit. External artifacts are deliberately absent until the repository's Maven classpath
     * is resolved. */
    private Map<String,com.wynk.codecontext.port.contract.source.KotlinAbiSurface> buildAndPersistSemanticCallSites(RepositoryRecord repo, UUID generation,
                                                   List<GitRepositoryManager.SourceFile> files, String commit, UUID previous) throws Exception {
        Path snapshot=Files.createTempDirectory("code-context-semantic-");
        try {
            List<GitRepositoryManager.SourceFile> javaFiles=files.stream().filter(f->f.path().endsWith(".java")).toList();
            for(var file:files){
                if(!file.path().endsWith(".java")&&!file.path().endsWith(".kt")&&!file.path().equals("pom.xml")&&!file.path().endsWith("/pom.xml"))continue;
                Path out=snapshot.resolve(file.path()).normalize();if(!out.startsWith(snapshot)||file.path().startsWith("/"))throw new IllegalArgumentException("unsafe repository path");Files.createDirectories(out.getParent());Files.writeString(out,file.content());
            }
            var roots=new LinkedHashSet<Path>();
            for(var f:javaFiles){
                int marker=f.path().indexOf("src/main/java/"); if(marker<0)marker=f.path().indexOf("src/test/java/");
                if(marker>=0)roots.add(snapshot.resolve(f.path().substring(0,marker)+(f.path().contains("src/test/java/")?"src/test/java":"src/main/java")));
            }
            if(roots.isEmpty()&&!javaFiles.isEmpty())roots.add(snapshot);
            Path mavenCache=Path.of(props.repositoryRoot()).toAbsolutePath().normalize().resolve(".maven-cache");
            var mavenResult=mavenClasspathResolver.resolve(snapshot,commit,mavenCache,MavenClasspathResolver.configuredRepositories());
            persistMavenResolution(repo,generation,commit,mavenResult);
            var kotlinAbi=new HashMap<String,com.wynk.codecontext.port.contract.source.KotlinAbiSurface>();
            var kotlinJars=new HashMap<String,Path>();
            var kotlinModules=files.stream().filter(f->f.path().endsWith(".kt"))
                    .map(f->moduleFor(snapshot,f.path(),mavenResult.modules())).distinct().toList();
            for(String module:MavenSourceLayout.compilationOrder(kotlinModules,mavenResult.modules())) {
                var cp=mavenResult.modules().stream().filter(m->m.modulePath().equals(module)).findFirst().orElse(null);
                var visible=MavenSourceLayout.visibleModules(module,mavenResult.modules());
                var sources=files.stream().filter(f->f.path().endsWith(".java")||f.path().endsWith(".kt"))
                        .filter(f->moduleFor(snapshot,f.path(),mavenResult.modules()).equals(module)
                                ||f.path().endsWith(".java")&&visible.contains(moduleFor(snapshot,f.path(),mavenResult.modules())))
                        .map(f->snapshot.resolve(f.path())).toList();
                var compilationJars=new ArrayList<Path>(cp==null?List.of():cp.jars());
                for(String dependency:visible)if(kotlinJars.containsKey(dependency))compilationJars.add(kotlinJars.get(dependency));
                var result=new com.wynk.codecontext.port.contract.source.KotlinJvmSemanticAnalyzer(
                        System.getenv().getOrDefault("KOTLIN_COMPILER","kotlinc"),
                        com.wynk.codecontext.port.contract.source.KotlinJvmSemanticAnalyzer.isolationMode(kotlinCompilerIsolation))
                        .analyze(snapshot,sources,compilationJars,Files.createTempDirectory(snapshot,"kotlin-output-"));
                for(var source:sources)if(source.toString().endsWith(".kt"))
                    jdbc.update("INSERT INTO semantic_call_sites(repository_id,generation_id,commit_sha,file_path,start_line,end_line,invocation,resolution_status,evidence,confidence,extractor_version) VALUES(?,?,?,?,1,1,?,'INCOMPLETE',?,0,'kotlin-compiler-jvm')",
                            repo.id(),generation,commit,snapshot.relativize(source).toString(),"<kotlin-analysis-completeness>",result.diagnostic());
                if(!result.complete()) {
                    kotlinAbi.put(module,new com.wynk.codecontext.port.contract.source.KotlinAbiSurface(List.of(),false,List.of(result.diagnostic())));
                    continue;
                }
                kotlinAbi.put(module,com.wynk.codecontext.port.contract.source.KotlinAbiSurface.read(result.jar()));
                kotlinJars.put(module,result.jar());
                for(var declaration:result.declarations()) {
                    var symbol=declaration.symbol();
                    ensureSemanticSymbol(repo,generation,commit,symbol.declaringType()+"#"+symbol.signature(),symbol.declaringType(),symbol.signature(),symbol.kind(),"RESOLVED");
                }
                for(var invocation:result.calls()) {
                    var call=invocation.call();
                    Long caller=ensureSemanticSymbol(repo,generation,commit,call.callerClass()+"#"+call.callerMethod(),call.callerClass(),call.callerMethod(),"METHOD","RESOLVED");
                    Long target=ensureSemanticSymbol(repo,generation,commit,call.declaringType()+"#"+call.signature(),call.declaringType(),call.signature(),"METHOD","RESOLVED");
                    String artifact=SemanticArtifactOwnership.find(call,cp);
                    persistSemanticCallSite(repo.id(),generation,commit,invocation.file(),call,call.evidence(),caller,target,artifact,
                            artifact==null?null:artifact.substring(artifact.lastIndexOf(':')+1));
                }
            }
            for(var file:javaFiles){
                String module=moduleFor(snapshot,file.path(),mavenResult.modules());
                var moduleCp=mavenResult.modules().stream().filter(m->m.modulePath().equals(module)).findFirst().orElse(null);
                String classpathFingerprint=moduleCp==null?"none":moduleCp.fingerprint();
                String analyzerVersion="javaparser-symbol-solver-3.27.1";
                Path source=snapshot.resolve(file.path()).normalize();
                List<Path> jars=new ArrayList<>(moduleCp==null?List.of():moduleCp.jars());
                for(String visible:MavenSourceLayout.visibleModules(module,mavenResult.modules()))if(kotlinJars.containsKey(visible))jars.add(kotlinJars.get(visible));
                List<Path> moduleRoots=MavenSourceLayout.sourceRoots(snapshot,module,roots,mavenResult.modules());
                if(moduleRoots.isEmpty())moduleRoots=List.of(snapshot);
                // Declarations are not always call-site endpoints. Reuse must still re-assert them so unchanged
                // exported methods are not dropped and then falsely reported as removals.
                for(var declaration:com.wynk.codecontext.port.contract.source.JavaSemanticCallSiteAnalyzer.declaredMethods(source,moduleRoots,jars))
                    ensureSemanticSymbol(repo,generation,commit,declaration.declaringType()+"#"+declaration.signature(),declaration.declaringType(),declaration.signature(),declaration.kind(),"RESOLVED");
                if(reuseJavaSemanticFile(repo,previous,generation,commit,file,classpathFingerprint,analyzerVersion))continue;
                var result=com.wynk.codecontext.port.contract.source.JavaSemanticCallSiteAnalyzer.analyze(source,moduleRoots,jars);
                if(!result.parseComplete()){
                    jdbc.update("INSERT INTO semantic_call_sites(repository_id,generation_id,commit_sha,file_path,caller_class,caller_method,start_line,end_line,invocation,resolution_status,evidence,confidence,extractor_version) VALUES(?,?,?,?,NULL,NULL,1,1,?,'INCOMPLETE',?,0,'javaparser-symbol-solver-3.27.1')",
                            repo.id(),generation,commit,file.path(),"<file-analysis-incomplete>",result.failureReason());
                    recordSemanticFingerprint(generation,file.path(),file.blobSha(),analyzerVersion,classpathFingerprint);
                    continue;
                }
                for(var call:result.callSites()){
                    String artifact=SemanticArtifactOwnership.find(call,moduleCp); String version=artifact==null?null:artifact.substring(artifact.lastIndexOf(':')+1);
                    String evidence=call.evidence()+(moduleCp==null?"; no Maven module classpath":"; module="+module+"; classpath="+moduleCp.fingerprint());
                    Long caller=call.callerClass()==null||call.callerMethod()==null?null:ensureSemanticSymbol(repo,generation,commit,
                            call.callerClass()+"#"+call.callerMethod(),call.callerClass(),call.callerMethod(),"METHOD","RESOLVED");
                    Long target=call.resolutionStatus().equals("RESOLVED")&&call.declaringType()!=null&&call.signature()!=null
                            ?ensureSemanticSymbol(repo,generation,commit,call.declaringType()+"#"+call.signature(),call.declaringType(),call.signature(),"METHOD","RESOLVED"):null;
                    persistSemanticCallSite(repo.id(),generation,commit,file.path(),call,evidence,caller,target,artifact,version);
                }
                recordSemanticFingerprint(generation,file.path(),file.blobSha(),analyzerVersion,classpathFingerprint);
            }
            return Map.copyOf(kotlinAbi);
        } finally {try(var paths=Files.walk(snapshot)){paths.sorted(Comparator.reverseOrder()).forEach(p->{try{Files.deleteIfExists(p);}catch(Exception ignored){}});}}
    }

    private boolean reuseJavaSemanticFile(RepositoryRecord repo,UUID previous,UUID generation,String commit,
                                          GitRepositoryManager.SourceFile file,String classpathFingerprint,String analyzerVersion) {
        if(previous==null)return false;
        Boolean reusable=jdbc.queryForObject("""
            SELECT EXISTS(
              SELECT 1 FROM semantic_file_fingerprints f
              JOIN generation_files gf ON gf.generation_id=f.generation_id AND gf.file_path=f.file_path
              WHERE f.generation_id=? AND f.file_path=? AND f.source_blob=? AND f.analyzer_version=?
                AND f.classpath_fingerprint=? AND gf.blob_sha=?)
            """,Boolean.class,previous,file.path(),file.blobSha(),analyzerVersion,classpathFingerprint,file.blobSha());
        if(!Boolean.TRUE.equals(reusable))return false;
        // Ensure symbols referenced by reused call sites exist in the new generation.
        jdbc.update("""
            INSERT INTO semantic_symbols(repository_id,generation_id,commit_sha,symbol_key,declaring_type,signature,symbol_kind,resolution_status)
            SELECT ?,?, ?,s.symbol_key,s.declaring_type,s.signature,s.symbol_kind,s.resolution_status
            FROM semantic_symbols s
            WHERE s.generation_id=? AND s.id IN (
              SELECT caller_symbol_id FROM semantic_call_sites WHERE generation_id=? AND file_path=? AND caller_symbol_id IS NOT NULL
              UNION SELECT target_symbol_id FROM semantic_call_sites WHERE generation_id=? AND file_path=? AND target_symbol_id IS NOT NULL)
            ON CONFLICT(generation_id,symbol_key) DO NOTHING
            """,repo.id(),generation,commit,previous,previous,file.path(),previous,file.path());
        jdbc.update("""
            INSERT INTO semantic_call_sites(repository_id,generation_id,commit_sha,file_path,caller_class,caller_method,
              start_line,end_line,invocation,declaring_type,resolved_signature,parameter_types,return_type,
              resolution_status,evidence,confidence,extractor_version,caller_symbol_id,target_symbol_id,
              dependency_artifact,dependency_version)
            SELECT ?,?,?,old.file_path,old.caller_class,old.caller_method,old.start_line,old.end_line,old.invocation,
                   old.declaring_type,old.resolved_signature,old.parameter_types,old.return_type,old.resolution_status,
                   old.evidence||'; SEMANTIC_REUSED',old.confidence,old.extractor_version,
                   caller.id,target.id,old.dependency_artifact,old.dependency_version
            FROM semantic_call_sites old
            LEFT JOIN semantic_symbols old_caller ON old_caller.id=old.caller_symbol_id
            LEFT JOIN semantic_symbols caller ON caller.generation_id=? AND caller.symbol_key=old_caller.symbol_key
            LEFT JOIN semantic_symbols old_target ON old_target.id=old.target_symbol_id
            LEFT JOIN semantic_symbols target ON target.generation_id=? AND target.symbol_key=old_target.symbol_key
            WHERE old.generation_id=? AND old.file_path=?
            """,repo.id(),generation,commit,generation,generation,previous,file.path());
        jdbc.update("""
            INSERT INTO semantic_call_edges(repository_id,generation_id,call_site_id,caller_symbol_id,target_symbol_id,
              resolution_status,evidence,confidence)
            SELECT ?,?,site.id,site.caller_symbol_id,site.target_symbol_id,site.resolution_status,site.evidence,site.confidence
            FROM semantic_call_sites site
            WHERE site.generation_id=? AND site.file_path=?
              AND NOT EXISTS(SELECT 1 FROM semantic_call_edges e WHERE e.call_site_id=site.id)
            """,repo.id(),generation,generation,file.path());
        recordSemanticFingerprint(generation,file.path(),file.blobSha(),analyzerVersion,classpathFingerprint);
        return true;
    }

    private void recordSemanticFingerprint(UUID generation,String filePath,String sourceBlob,String analyzerVersion,String classpathFingerprint) {
        jdbc.update("""
            INSERT INTO semantic_file_fingerprints(generation_id,file_path,source_blob,analyzer_version,classpath_fingerprint)
            VALUES(?,?,?,?,?) ON CONFLICT DO NOTHING
            """,generation,filePath,sourceBlob,analyzerVersion,classpathFingerprint);
    }

    Long persistSemanticCallSite(UUID repositoryId, UUID generationId, String commitSha, String filePath,
                                 com.wynk.codecontext.port.contract.source.JavaSemanticCallSiteAnalyzer.CallSite call,
                                 String evidence, Long callerSymbolId, Long targetSymbolId,
                                 String dependencyArtifact, String dependencyVersion) throws Exception {
        double confidence = "RESOLVED".equals(call.resolutionStatus()) ? 0.85 : 0.0;
        Long callId = jdbc.queryForObject("""
INSERT INTO semantic_call_sites(repository_id,generation_id,commit_sha,file_path,caller_class,caller_method,
 start_line,end_line,invocation,declaring_type,resolved_signature,parameter_types,return_type,
 resolution_status,evidence,confidence,extractor_version,caller_symbol_id,target_symbol_id,dependency_artifact,dependency_version)
VALUES(?,?,?,?,?,?,?,?,?,?,?,?::jsonb,?,?,?,?,?,?,?,?,?) RETURNING id
""", Long.class,
                repositoryId,generationId,commitSha,filePath,call.callerClass(),call.callerMethod(),
                Math.max(1,call.startLine()),Math.max(1,call.endLine()),call.expression(),call.declaringType(),
                call.signature(),objectMapper.writeValueAsString(call.parameterTypes()),call.returnType(),
                call.resolutionStatus(),evidence,confidence,call.evidence().startsWith("KOTLIN_COMPILER")?"kotlin-compiler-jvm":"javaparser-symbol-solver-3.27.1",callerSymbolId,targetSymbolId,dependencyArtifact,dependencyVersion);
        jdbc.update("INSERT INTO semantic_call_edges(repository_id,generation_id,call_site_id,caller_symbol_id,target_symbol_id,resolution_status,evidence,confidence) VALUES(?,?,?,?,?,?,?,?)",
                repositoryId,generationId,callId,callerSymbolId,targetSymbolId,call.resolutionStatus(),evidence,confidence);
        return callId;
    }

    private static String moduleFor(Path snapshot,String file,List<MavenClasspathResolver.ModuleClasspath> modules) {
        return MavenSourceLayout.moduleFor(file,modules);
    }
    private void persistMavenResolution(RepositoryRecord repo,UUID generation,String commit,MavenClasspathResolver.Result result) throws Exception {
        if(result.modules().isEmpty()) {
            if(!result.complete()) jdbc.update("INSERT INTO maven_module_classpaths(repository_id,generation_id,commit_sha,module_path,resolver_version,resolution_status,reason) VALUES(?,?,?,'',?,'INCOMPLETE',?) ON CONFLICT(generation_id,module_path) DO UPDATE SET resolution_status='INCOMPLETE',reason=excluded.reason,resolved_at=now()",
                    repo.id(),generation,commit,MavenClasspathResolver.VERSION,result.reason());
            return;
        }
        for(var module:result.modules()) {
            jdbc.update("INSERT INTO maven_module_classpaths(repository_id,generation_id,commit_sha,module_path,group_id,artifact_id,version,packaging,classpath_fingerprint,resolver_version,resolution_status,reason,reactor_modules) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?::jsonb) ON CONFLICT(generation_id,module_path) DO UPDATE SET group_id=excluded.group_id,artifact_id=excluded.artifact_id,version=excluded.version,packaging=excluded.packaging,classpath_fingerprint=excluded.classpath_fingerprint,resolver_version=excluded.resolver_version,resolution_status=excluded.resolution_status,reason=excluded.reason,reactor_modules=excluded.reactor_modules,resolved_at=now()",
                    repo.id(),generation,commit,module.modulePath(),module.groupId(),module.artifactId(),module.version(),module.packaging(),module.fingerprint(),MavenClasspathResolver.VERSION,module.status(),module.reason(),objectMapper.writeValueAsString(module.reactorModules()));
            jdbc.update("DELETE FROM maven_module_dependencies WHERE generation_id=? AND module_path=?",generation,module.modulePath());
            for(var dependency:module.dependencies()) jdbc.update("INSERT INTO maven_module_dependencies(generation_id,module_path,group_id,artifact_id,version,classifier,scope,transitive,optional,artifact_path,artifact_sha256,exclusions) VALUES(?,?,?,?,?,?,?,?,?,?,?,?::jsonb) ON CONFLICT DO NOTHING",
                    generation,module.modulePath(),dependency.groupId(),dependency.artifactId(),dependency.version(),dependency.classifier(),dependency.scope(),dependency.transitive(),dependency.optional(),dependency.artifact().toString(),dependency.sha256(),"[]");
        }
    }

    private Long ensureSemanticSymbol(RepositoryRecord repo,UUID generation,String commit,String key,String declaringType,
                                      String signature,String kind,String status) {
        return jdbc.queryForObject("INSERT INTO semantic_symbols(repository_id,generation_id,commit_sha,symbol_key,declaring_type,signature,symbol_kind,resolution_status) VALUES(?,?,?,?,?,?,?,?) ON CONFLICT(generation_id,symbol_key) DO UPDATE SET resolution_status=CASE WHEN semantic_symbols.resolution_status='RESOLVED' THEN semantic_symbols.resolution_status ELSE excluded.resolution_status END RETURNING id",Long.class,
                repo.id(),generation,commit,key,declaringType,signature,kind,status);
    }

    private void buildAndPersistContractIndex(RepositoryRecord repo, UUID generation, List<GitRepositoryManager.SourceFile> files, String commit, Map<String,com.wynk.codecontext.port.contract.source.KotlinAbiSurface> kotlinAbi) throws Exception {
        Path snapshot = Files.createTempDirectory("code-context-contract-");
        ContractModels.ContractIndex index;
        try {
            for (var file : files) {
                Path out = snapshot.resolve(file.path()).normalize();
                if (!out.startsWith(snapshot) || file.path().startsWith("/")) throw new IllegalArgumentException("unsafe repository path");
                Files.createDirectories(out.getParent());
                Files.writeString(out, file.content());
            }
            var context = new RepositoryContext(repo.owner(), repo.name(), commit, repo.defaultBranch(), snapshot);
            index = graphSymbolBinder.bind(com.wynk.codecontext.port.contract.source.KotlinAbiContracts.enrich(contractIndexBuilder.build(context,java.util.Set.of(),new GenerationContractExtractionCache(jdbc,objectMapper,generation,files)),kotlinAbi), generation);
        } finally {
            try (var paths = Files.walk(snapshot)) {
                paths.sorted(Comparator.reverseOrder()).forEach(p -> { try { Files.deleteIfExists(p); } catch (Exception ignored) { } });
            }
        }
        String extractorVersions = objectMapper.writeValueAsString(index.extractorVersions());
        jdbc.update("INSERT INTO contract_index_metadata(generation_id,index_schema_version,extractor_versions,compatibility_rules_version,generator_version,generated_at,index_hash,export_count,import_count) VALUES(?,?,?::jsonb,?,?,?,?,?,?)",
                generation, index.indexSchemaVersion(), extractorVersions, index.compatibilityRulesVersion(), index.generatorVersion(), Timestamp.from(index.generatedAt()), index.indexHash(), index.exports().size(), index.imports().size());
        for (var entry : index.exports()) {
            Map<String,Object> storedMetadata=storedMetadata(entry.metadata(),entry.sourceFile(),entry.symbol(),entry.contract().version());
            String metadata = objectMapper.writeValueAsString(storedMetadata);
            jdbc.update("INSERT INTO contracts(generation_id,contract_type,canonical_key,role,symbol,file_path,line,dependency_version,evidence,confidence,content_hash,metadata) VALUES(?,?,?,'EXPORT',?,?,?,?,?,?,?,?::jsonb)",
                    generation, entry.type().name(), entry.canonicalKey(), entry.symbol(), safePath(entry.sourceFile()), sourceLine(entry.metadata()), entry.contract().version(), evidence(entry.symbol(), entry.metadata()), extractionConfidence(entry.metadata()), contentHash(entry.canonicalKey(), entry.contentHash()), metadata);
        }
        for (var entry : index.imports()) {
            Map<String,Object> storedMetadata=storedMetadata(entry.metadata(),entry.sourceFile(),entry.symbol(),entry.contract().version());
            String metadata = objectMapper.writeValueAsString(storedMetadata);
            jdbc.update("INSERT INTO contracts(generation_id,contract_type,canonical_key,role,symbol,file_path,line,dependency_version,evidence,confidence,content_hash,metadata) VALUES(?,?,?,'IMPORT',?,?,?,?,?,?,?,?::jsonb)",
                    generation, entry.type().name(), entry.canonicalKey(), entry.symbol(), safePath(entry.sourceFile()), sourceLine(entry.metadata()), entry.dependencyVersion(), evidence(entry.symbol(), entry.metadata()), extractionConfidence(entry.metadata()), sha256(entry.canonicalKey()), metadata);
        }
    }

    private static String safePath(String path) { return path == null || path.isBlank() ? "<unknown>" : path; }
    private static int sourceLine(Map<String,Object> metadata) {
        Object range = metadata.get("sourceRange");
        if (range instanceof Map<?,?> map && map.get("startLine") instanceof Number n) return Math.max(1, n.intValue());
        if (metadata.get("boundStartLine") instanceof Number n) return Math.max(1,n.intValue());
        return 1;
    }
    private static String evidence(String symbol, Map<String,Object> metadata) {
        Object kind = metadata.get("evidenceType");
        return (kind == null ? "Contract extractor evidence" : kind.toString()) + (symbol == null ? "" : ": " + symbol);
    }
    private static Map<String,Object> storedMetadata(Map<String,Object> original,String file,String symbol,String identityVersion) {
        var result=new LinkedHashMap<>(original);
        result.put("extractionConfidence",extractionConfidence(original));
        boolean lineKnown=original.get("sourceRange") instanceof Map<?,?> range&&range.get("startLine") instanceof Number||original.get("boundStartLine") instanceof Number;
        result.put("sourceLineKnown",lineKnown);
        result.put("evidenceComplete",original.get("evidenceType")!=null&&file!=null&&!file.isBlank()&&symbol!=null&&!symbol.isBlank()&&lineKnown);
        if(identityVersion!=null) result.put("contractIdentityVersion",identityVersion);
        return Map.copyOf(result);
    }
    private static double extractionConfidence(Map<String,Object> metadata) {
        Object type = metadata.get("evidenceType");
        if (type == null) return 0.60;
        return switch (type.toString()) {
            case "DETERMINISTIC" -> 1.0;
            case "BUILD_METADATA", "PACKAGE_METADATA" -> 0.95;
            case "AST_ANALYSIS", "STATIC_ANALYSIS", "CONTRACT_ANALYSIS" -> 0.85;
            case "RUNTIME_EVIDENCE" -> 0.90;
            case "SEMANTIC_INFERENCE" -> 0.60;
            case "LLM_INFERENCE" -> 0.40;
            default -> 0.50;
        };
    }
    private static String contentHash(String key, String hash) { return hash == null || hash.isBlank() ? sha256(key) : hash; }
    private static int line(Optional<com.github.javaparser.Position> p){return p.map(x->x.line).orElse(1);}
    private static List<Chunk> split(String text,int startLine,int maxChars){
        return BoundedTextChunks.split(text,startLine,maxChars).stream()
                .map(piece->new Chunk(piece.text(),piece.firstLine(),piece.lastLine())).toList();
    }
    private static String sha256(String s) { try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8))); } catch(Exception e) { throw new IllegalStateException(e); } }
    private static String vectorLiteral(float[] v){return "["+String.join(",",java.util.stream.IntStream.range(0,v.length).mapToObj(i->Float.toString(v[i])).toList())+"]";}
    static String sqlDiagnosticChain(Throwable failure) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        List<String> details = new ArrayList<>();
        boolean sqlFailure=false;
        for (Throwable current = failure; current != null && seen.add(current); current = current.getCause()) {
            StringBuilder detail = new StringBuilder(current.getClass().getName());
            if (current instanceof SQLException sql) {
                sqlFailure=true;
                detail.append("[SQLSTATE=").append(Objects.toString(sql.getSQLState(), "unknown"));
                if ("org.postgresql.util.PSQLException".equals(current.getClass().getName())) {
                    detail.append(", message=").append(Objects.toString(sql.getMessage(), "unknown"));
                    appendPostgresServerFields(detail, current);
                }
                detail.append(']');
                for (SQLException next = sql.getNextException(); next != null && seen.add(next); next = next.getNextException()) {
                    StringBuilder nextDetail = new StringBuilder(next.getClass().getName())
                            .append("[SQLSTATE=").append(Objects.toString(next.getSQLState(), "unknown"));
                    if ("org.postgresql.util.PSQLException".equals(next.getClass().getName())) {
                        nextDetail.append(", message=").append(Objects.toString(next.getMessage(), "unknown"));
                        appendPostgresServerFields(nextDetail, next);
                    }
                    details.add(nextDetail.append(']').toString());
                }
            }
            details.add(detail.toString());
        }
        return sqlFailure?String.join(" <- ", details):"";
    }

    private static void appendPostgresServerFields(StringBuilder detail, Throwable exception) {
        try {
            Object serverError = exception.getClass().getMethod("getServerErrorMessage").invoke(exception);
            if (serverError == null) return;
            for (String field : List.of("schema", "table", "column", "constraint")) {
                Object value = serverError.getClass().getMethod("get" + Character.toUpperCase(field.charAt(0)) + field.substring(1)).invoke(serverError);
                if (value != null && !value.toString().isBlank()) detail.append(", ").append(field).append('=').append(value);
            }
        } catch (ReflectiveOperationException ignored) {
            // PostgreSQL server detail fields are optional across driver and server error types.
        }
    }
    private static String truncate(String s){if(s==null)return "indexing failed";return s.substring(0,Math.min(s.length(),1500));}
    private record Job(UUID repositoryId,String sha,int attempt,boolean isolatedSnapshot,String ref,Long pull){}
    private record RepositorySnapshot(RepositoryRecord repository,long revision){}
    private record Symbol(String type,String name,String qualified,int start,int end,String text,int textStart,String owner,int offsetStart,int offsetEnd){
        private Symbol(String type,String name,String qualified,int start,int end,String text){this(type,name,qualified,start,end,text,start,null,-1,-1);}
    }
    private record Chunk(String text,int start,int end){}
}
