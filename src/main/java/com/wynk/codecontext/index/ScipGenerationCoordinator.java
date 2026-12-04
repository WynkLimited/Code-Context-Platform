package com.wynk.codecontext.index;

import com.wynk.codecontext.security.AuditRedaction;
import com.wynk.codecontext.security.PathContainment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Durable SCIP generation request lifecycle. Push/PR indexing enqueues a request per
 * exact commit. Trusted CI producers write validated artifacts into the read-only inbox;
 * an optional isolated worker may fulfill requests using the pinned scripts. Late artifacts
 * trigger a re-index through the existing {@link IndexingService} job queue.
 */
@Service
public class ScipGenerationCoordinator {
    private static final Logger LOGGER = LoggerFactory.getLogger(ScipGenerationCoordinator.class);

    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final IndexingService indexing;
    private final String inbox;
    private final String requestOutbox;
    private final String producerMode;

    @Autowired
    public ScipGenerationCoordinator(JdbcTemplate jdbc, JsonMapper json, @Lazy IndexingService indexing,
                                     @Value("${code-context.scip-inbox:}") String inbox,
                                     @Value("${code-context.scip-request-outbox:}") String requestOutbox,
                                     @Value("${code-context.scip-producer-mode:external}") String producerMode) {
        this.jdbc = jdbc;
        this.json = json;
        this.indexing = indexing;
        this.inbox = inbox == null ? "" : inbox;
        this.requestOutbox = requestOutbox == null ? "" : requestOutbox;
        this.producerMode = producerMode == null || producerMode.isBlank()
                ? "external" : producerMode.trim().toLowerCase(Locale.ROOT);
    }

    /** Idempotent durable request for an exact commit. No-op when SCIP is disabled. */
    public UUID request(UUID repository, String commit, UUID triggerJob) {
        if ("disabled".equals(producerMode) || repository == null || commit == null || !commit.matches("[0-9a-fA-F]{40}")) {
            return null;
        }
        String sha = commit.toLowerCase(Locale.ROOT);
        String producer = "isolated-worker".equals(producerMode) ? "ISOLATED_WORKER" : "EXTERNAL_CI";
        UUID id = jdbc.queryForObject("""
            INSERT INTO scip_generation_requests(repository_id,commit_sha,trigger_job_id,producer,state)
            VALUES(?,?,?,?,'QUEUED')
            ON CONFLICT(repository_id,commit_sha) DO UPDATE
              SET trigger_job_id=COALESCE(excluded.trigger_job_id,scip_generation_requests.trigger_job_id),
                  updated_at=now(),
                  state=CASE
                    WHEN scip_generation_requests.state IN ('INGESTED','READY') THEN scip_generation_requests.state
                    WHEN scip_generation_requests.state='FAILED' AND scip_generation_requests.attempt>=3
                      THEN scip_generation_requests.state
                    ELSE 'QUEUED'
                  END,
                  available_at=CASE
                    WHEN scip_generation_requests.state IN ('INGESTED','READY') THEN scip_generation_requests.available_at
                    ELSE now()
                  END,
                  error=CASE
                    WHEN scip_generation_requests.state IN ('INGESTED','READY') THEN scip_generation_requests.error
                    ELSE NULL
                  END
            RETURNING id
            """, UUID.class, repository, sha, triggerJob, producer);
        // Publish the producer descriptor with the durable row so CI never waits on the poller race.
        if (id != null && !requestOutbox.isBlank() && "EXTERNAL_CI".equals(producer)) {
            try {
                writeExternalRequest(Path.of(requestOutbox), json, repository, sha);
            } catch (Exception failure) {
                LOGGER.warn("scip.request.outbox_failed repository={} commit={} cause={}",
                        repository, sha, AuditRedaction.redact(failure.toString()));
            }
        }
        return id;
    }

    /** Mark a matching request ingested after a generation persists the artifact digest. */
    public void markIngested(UUID repository, String commit, String artifactSha256, String dependencyFingerprint) {
        if (repository == null || commit == null || artifactSha256 == null) return;
        jdbc.update("""
            UPDATE scip_generation_requests
               SET state='INGESTED',artifact_sha256=?,dependency_fingerprint=COALESCE(?,dependency_fingerprint),
                   error=NULL,updated_at=now()
             WHERE repository_id=? AND commit_sha=? AND state IN ('QUEUED','REQUESTED','READY','FAILED')
            """, artifactSha256, dependencyFingerprint, repository, commit.toLowerCase(Locale.ROOT));
        if (dependencyFingerprint != null) {
            jdbc.update("""
                UPDATE index_generations SET scip_dependency_fingerprint=?
                 WHERE repository_id=? AND commit_sha=? AND scip_fingerprint=?
                """, dependencyFingerprint, repository, commit.toLowerCase(Locale.ROOT), artifactSha256);
        }
    }

    @Scheduled(fixedDelayString = "${SCIP_REQUEST_POLL_MS:2000}")
    public void pollRequests() {
        if ("disabled".equals(producerMode)) return;
        for (int i = 0; i < 8; i++) {
            List<UUID> claimed = jdbc.query("""
                WITH candidate AS (
                  SELECT id FROM scip_generation_requests
                   WHERE state IN ('QUEUED','REQUESTED') AND available_at<=now()
                   ORDER BY available_at,created_at FOR UPDATE SKIP LOCKED LIMIT 1)
                UPDATE scip_generation_requests r
                   SET state='REQUESTED',attempt=attempt+1,updated_at=now()
                  FROM candidate WHERE r.id=candidate.id
                RETURNING r.id
                """, (rs, n) -> rs.getObject(1, UUID.class));
            if (claimed.isEmpty()) return;
            processRequest(claimed.getFirst());
        }
    }

    @Scheduled(fixedDelayString = "${SCIP_LATE_ARTIFACT_POLL_MS:5000}")
    public void pollLateArtifacts() {
        if ("disabled".equals(producerMode) || inbox.isBlank()) return;
        List<Map<String, Object>> pending = jdbc.queryForList("""
            SELECT r.id,r.repository_id,r.commit_sha,r.artifact_sha256
            FROM scip_generation_requests r
            JOIN repositories repo ON repo.id=r.repository_id AND repo.enabled
            WHERE r.state IN ('REQUESTED','READY')
            ORDER BY r.updated_at
            LIMIT 32
            """);
        for (Map<String, Object> row : pending) {
            UUID repository = (UUID) row.get("repository_id");
            String commit = (String) row.get("commit_sha");
            try {
                var artifact = ScipArtifact.load(inbox, repository, commit, json);
                if (artifact == null) continue;
                jdbc.update("""
                    UPDATE scip_generation_requests
                       SET state='READY',artifact_sha256=?,error=NULL,updated_at=now()
                     WHERE id=? AND state IN ('REQUESTED','READY')
                    """, artifact.fingerprint(), row.get("id"));
                String fingerprint = artifact.fingerprint();
                boolean needsIsolated = Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS(
                      SELECT 1 FROM index_generations g
                       WHERE g.repository_id=? AND g.commit_sha=?
                         AND g.isolated_snapshot AND g.snapshot_ready
                         AND (g.scip_fingerprint IS DISTINCT FROM ?))
                    """, Boolean.class, repository, commit, fingerprint));
                boolean needsDefaultPath = Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS(
                      SELECT 1 FROM index_generations g
                       WHERE g.repository_id=? AND g.commit_sha=?
                         AND NOT g.isolated_snapshot
                         AND (g.published OR g.snapshot_ready)
                         AND (g.scip_fingerprint IS DISTINCT FROM ?))
                    """, Boolean.class, repository, commit, fingerprint));
                // Isolated PR/snapshot generations and default-path generations must both receive late SCIP.
                if (needsIsolated) indexing.enqueueSnapshotScipLate(repository, commit, fingerprint);
                if (needsDefaultPath) {
                    var identity = jdbc.queryForList("SELECT owner,name FROM repositories WHERE id=?", repository);
                    if (!identity.isEmpty()) {
                        // Include artifact digest so rotated SCIP for the same commit can re-enqueue.
                        indexing.enqueue((String) identity.getFirst().get("owner"),
                                (String) identity.getFirst().get("name"), commit,
                                "scip-late:" + repository + ":" + commit + ":" + fingerprint);
                    }
                }
            } catch (Exception failure) {
                LOGGER.warn("scip.late_artifact.failed repository={} commit={} cause={}",
                        repository, commit, AuditRedaction.redact(failure.toString()));
                fail((UUID) row.get("id"), failure);
            }
        }
    }

    private void processRequest(UUID id) {
        Map<String, Object> row = jdbc.queryForMap("""
            SELECT repository_id,commit_sha,producer,attempt FROM scip_generation_requests WHERE id=?
            """, id);
        UUID repository = (UUID) row.get("repository_id");
        String commit = (String) row.get("commit_sha");
        int attempt = ((Number) row.get("attempt")).intValue();
        try {
            if (!inbox.isBlank()) {
                var existing = ScipArtifact.load(inbox, repository, commit, json);
                if (existing != null) {
                    jdbc.update("""
                        UPDATE scip_generation_requests
                           SET state='READY',artifact_sha256=?,error=NULL,updated_at=now()
                         WHERE id=?
                        """, existing.fingerprint(), id);
                    return;
                }
            }
            writeExternalRequest(Path.of(requestOutbox), json, repository, commit);
            // Isolated worker fulfillment remains operator-driven through the pinned scripts.
            // The platform records the request and waits for a validated inbox artifact.
            jdbc.update("""
                UPDATE scip_generation_requests
                   SET available_at=now() + make_interval(secs => LEAST(300, 5 * power(2, GREATEST(attempt-1,0))::int)),
                       updated_at=now()
                 WHERE id=? AND state='REQUESTED'
                """, id);
        } catch (Exception failure) {
            LOGGER.warn("scip.request.failed id={} attempt={} cause={}", id, attempt,
                    AuditRedaction.redact(failure.toString()));
            fail(id, failure);
        }
    }

    /** Writes a durable request descriptor for trusted CI producers. Empty outbox is a no-op. */
    static void writeExternalRequest(Path outbox, JsonMapper json, UUID repository, String commit) throws Exception {
        if (outbox == null || outbox.toString().isBlank()) return;
        Files.createDirectories(outbox);
        Path base = outbox.toRealPath();
        Path repoDir = base.resolve(repository.toString());
        Files.createDirectories(repoDir);
        PathContainment.rejectSymlinkAncestors(base, repoDir);
        Path request = repoDir.resolve(commit + ".request.json");
        PathContainment.rejectSymlinkAncestors(base, request);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("repositoryId", repository.toString());
        body.put("commit", commit);
        body.put("scipJavaVersion", ScipArtifact.TOOL_VERSION);
        body.put("producer", "EXTERNAL_CI");
        body.put("language", "java");
        body.put("kotlinScip", "UNSUPPORTED_RETAIN_COMPILER_ANALYSIS");
        body.put("runner", "scripts/ci/run-isolated-scip-java.sh");
        body.put("inboxLayout", Map.of(
                "artifact", repository + "/" + commit + ".scip",
                "manifest", repository + "/" + commit + ".json",
                "requiredManifestFields", List.of("commit", "scipJavaVersion", "sha256", "blobs",
                        "producer", "moduleIdentity", "dependencyFingerprint", "compilerVersion", "indexerVersion")));
        byte[] bytes = json.writeValueAsBytes(body);
        Files.write(request, bytes, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE);
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        LOGGER.info("scip.request.published repository={} commit={} digest={}", repository, commit, digest);
    }

    private void fail(UUID id, Exception failure) {
        String message = AuditRedaction.redact(String.valueOf(failure.getMessage()));
        if (message.length() > 500) message = message.substring(0, 500);
        jdbc.update("""
            UPDATE scip_generation_requests
               SET state=CASE WHEN attempt>=3 THEN 'FAILED' ELSE 'QUEUED' END,
                   error=?, updated_at=now(),
                   available_at=now() + make_interval(secs => LEAST(300, 5 * power(2, GREATEST(attempt-1,0))::int))
             WHERE id=?
            """, message.getBytes(StandardCharsets.UTF_8).length > 0 ? message : failure.getClass().getSimpleName(), id);
    }
}
