package com.wynk.codecontext.runtime;

import com.wynk.codecontext.index.IndexingService;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.eclipse.jgit.lib.ObjectId;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Receives deployment and service-graph evidence from authorized producers. */
@RestController
@RequestMapping("/api/repositories/{owner}/{name}")
public class DeploymentController {
    private final JdbcTemplate jdbc;
    private final IndexingService indexing;
    private final TransactionTemplate transactions;

    public DeploymentController(JdbcTemplate jdbc,IndexingService indexing,PlatformTransactionManager manager) {
        this.jdbc=jdbc;
        this.indexing=indexing;
        this.transactions=new TransactionTemplate(manager);
    }

    public record Release(String service,String environment,String commit,String artifactDigest,Instant startedAt) {}
    public record Health(String outcome,Instant observedAt,String evidenceKey) {}
    public record End(Instant endedAt) {}
    public record Observation(UUID sourceDeployment,UUID destinationDeployment,String kind,String destination,
                              Instant windowStart,Instant windowEnd,long eventCount,String evidenceKey,String httpMethod) {}

    @PutMapping("/deployments/{id}")
    public Map<String,Object> record(@PathVariable String owner,@PathVariable String name,@PathVariable UUID id,
                                     @RequestBody Release release,Authentication auth) {
        requireAdmin(auth);
        if(!token(release.service)||!token(release.environment)||release.commit==null||!ObjectId.isId(release.commit)
                ||release.artifactDigest==null||!release.artifactDigest.matches("sha256:[a-f0-9]{64}")||!validTime(release.startedAt))
            throw badRequest();
        String commit=release.commit.toLowerCase(java.util.Locale.ROOT);
        return transactions.execute(status -> {
            var repo=authorizedRepository(owner,name,auth);
            UUID repository=(UUID)repo.get("id");
            int changed=jdbc.update("""
                INSERT INTO deployments(id,repository_id,repository_revision,service,environment,commit_sha,artifact_digest,started_at)
                VALUES(?,?,?,?,?,?,?,?) ON CONFLICT DO NOTHING
                """,id,repository,repo.get("configuration_revision"),release.service,release.environment,commit,release.artifactDigest,
                Timestamp.from(release.startedAt));
            if(changed==1) {
                UUID job=indexing.enqueueSnapshot(repository,commit);
                jdbc.update("UPDATE deployments SET job_id=? WHERE id=?",job,id);
            } else if (!Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM deployments WHERE id=? AND repository_id=? AND repository_revision=?
                  AND service=? AND environment=? AND commit_sha=? AND artifact_digest=? AND started_at=?)
                """,Boolean.class,id,repository,repo.get("configuration_revision"),release.service,release.environment,commit,
                release.artifactDigest,Timestamp.from(release.startedAt)))) throw conflict();
            new ServiceRegistryService(jdbc).registerDeploymentService(
                    repository, String.valueOf(repo.get("team")), release.service, release.environment);
            return Map.of("id",id,"commit",commit);
        });
    }

    @PutMapping("/deployments/{id}/health/{event}")
    public Map<String,Object> health(@PathVariable String owner,@PathVariable String name,@PathVariable UUID id,
                                     @PathVariable UUID event,@RequestBody Health health,Authentication auth) {
        requireAdmin(auth);
        if (!("GOOD".equals(health.outcome) || "FAILED".equals(health.outcome))
                || !validTime(health.observedAt) || !token(health.evidenceKey)) throw badRequest();
        return transactions.execute(status -> {
            var repo=authorizedRepository(owner,name,auth);
            var observed=Timestamp.from(health.observedAt);
            var releases=jdbc.queryForList("""
                SELECT id FROM deployments WHERE id=? AND repository_id=? AND repository_revision=?
                  AND started_at<=? AND (ended_at IS NULL OR ended_at>=?) FOR SHARE
                """,id,repo.get("id"),repo.get("configuration_revision"),observed,observed);
            if(releases.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"deployment evidence unavailable");
            int inserted=jdbc.update("""
                INSERT INTO deployment_health_events(id,deployment_id,outcome,observed_at,evidence_key)
                VALUES(?,?,?,?,?) ON CONFLICT DO NOTHING
                """,event,id,health.outcome,observed,health.evidenceKey);
            if(inserted==0 && !Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM deployment_health_events
                  WHERE id=? AND deployment_id=? AND outcome=? AND observed_at=? AND evidence_key=?)
                """,Boolean.class,event,id,health.outcome,observed,health.evidenceKey))) throw conflict();
            return Map.of("deployment",id,"event",event,"outcome",health.outcome);
        });
    }

    @PutMapping("/deployments/{id}/end")
    public Map<String,Object> end(@PathVariable String owner,@PathVariable String name,@PathVariable UUID id,
                                  @RequestBody End end,Authentication auth) {
        requireAdmin(auth);
        if(!validTime(end.endedAt))throw badRequest();
        return transactions.execute(status -> {
            var repo=authorizedRepository(owner,name,auth);
            var ended=Timestamp.from(end.endedAt);
            int changed=jdbc.update("""
                UPDATE deployments d SET ended_at=? WHERE d.id=? AND d.repository_id=? AND d.repository_revision=?
                  AND d.started_at<? AND (d.ended_at IS NULL OR d.ended_at=?)
                  AND NOT EXISTS(SELECT 1 FROM runtime_observations o WHERE
                    (o.source_deployment=d.id OR o.destination_deployment=d.id) AND o.window_end>?)
                """,ended,id,repo.get("id"),repo.get("configuration_revision"),ended,ended,ended);
            if(changed!=1)throw conflict();
            return Map.of("id",id,"endedAt",end.endedAt);
        });
    }

    @PutMapping("/runtime-observations/{id}")
    public Map<String,Object> observe(@PathVariable String owner,@PathVariable String name,@PathVariable UUID id,
                                     @RequestBody Observation observation,Authentication auth) {
        requireAdmin(auth);
        if(observation.sourceDeployment==null||observation.destinationDeployment==null
                ||!validTime(observation.windowStart)||!validTime(observation.windowEnd)
                ||!observation.windowEnd.isAfter(observation.windowStart)
                ||Duration.between(observation.windowStart,observation.windowEnd).compareTo(Duration.ofHours(1))>0
                ||observation.eventCount<0||!token(observation.evidenceKey)||!validDestination(observation))throw badRequest();
        return transactions.execute(status -> {
            var repo=authorizedRepository(owner,name,auth);
            var deployments=jdbc.queryForList("""
                SELECT d.id,d.repository_id,d.environment FROM deployments d
                JOIN repositories r ON r.id=d.repository_id AND r.enabled AND r.configuration_revision=d.repository_revision
                JOIN team_repository_access a ON a.repository_id=r.id AND a.team=?
                WHERE d.id IN (?,?) AND d.started_at<=? AND (d.ended_at IS NULL OR d.ended_at>=?)
                ORDER BY d.id FOR UPDATE OF d
                """,auth.getPrincipal(),observation.sourceDeployment,observation.destinationDeployment,
                Timestamp.from(observation.windowStart),Timestamp.from(observation.windowEnd));
            var source=deployment(deployments,observation.sourceDeployment);
            var destination=deployment(deployments,observation.destinationDeployment);
            if(!repo.get("id").equals(source.get("repository_id"))||!source.get("environment").equals(destination.get("environment")))
                throw new ResponseStatusException(HttpStatus.NOT_FOUND,"deployment evidence unavailable");
            Object[] args={id,observation.sourceDeployment,observation.destinationDeployment,observation.kind,observation.destination,
                    Timestamp.from(observation.windowStart),Timestamp.from(observation.windowEnd),observation.eventCount,observation.evidenceKey,observation.httpMethod};
            int changed=jdbc.update("""
                INSERT INTO runtime_observations(id,source_deployment,destination_deployment,kind,destination,window_start,window_end,event_count,evidence_key,http_method)
                VALUES(?,?,?,?,?,?,?,?,?,?) ON CONFLICT DO NOTHING
                """,args);
            if(changed==0&&!Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM runtime_observations WHERE id=? AND source_deployment=? AND destination_deployment=?
                   AND kind=? AND destination=? AND window_start=? AND window_end=? AND event_count=? AND evidence_key=? AND http_method IS NOT DISTINCT FROM ?)
                """,Boolean.class,args)))throw conflict();
            return Map.of("id",id,"evidenceType","RUNTIME_OBSERVED");
        });
    }

    private Map<String,Object> authorizedRepository(String owner,String name,Authentication auth) {
        return jdbc.queryForList("""
            SELECT r.id,r.configuration_revision FROM repositories r JOIN team_repository_access a ON a.repository_id=r.id
            WHERE r.owner=? AND r.name=? AND r.enabled AND a.team=? FOR SHARE OF r
            """,owner,name,auth.getPrincipal()).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"repository not found"));
    }

    private static Map<String,Object> deployment(List<Map<String,Object>> rows,UUID id) {
        return rows.stream().filter(row->id.equals(row.get("id"))).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"deployment evidence unavailable"));
    }

    private static boolean validDestination(Observation o) {
        if(o.httpMethod!=null && (!"HTTP_ROUTE".equals(o.kind) || !o.httpMethod.matches("GET|POST|PUT|PATCH|DELETE|HEAD|OPTIONS")))return false;
        if(o.kind==null||o.destination==null||o.destination.length()>255)return false;
        return switch(o.kind) {
            case "SERVICE" -> o.destination.isEmpty();
            case "KAFKA_TOPIC" -> token(o.destination);
            case "HTTP_ROUTE" -> o.destination.matches("/[A-Za-z0-9_./{}:-]*");
            default -> false;
        };
    }

    private static boolean token(String value) {return value!=null&&value.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}");}
    private static boolean validTime(Instant time) {
        return time!=null&&time.isAfter(Instant.EPOCH)&&!time.isAfter(Instant.now().plusSeconds(300));
    }

    private static void requireAdmin(Authentication auth) {
        if(auth.getAuthorities().stream().noneMatch(authority->authority.getAuthority().equals("ROLE_ADMIN")))
            throw new AccessDeniedException("evidence ingestion requires a repository administrator key");
    }

    private static ResponseStatusException badRequest() {return new ResponseStatusException(HttpStatus.BAD_REQUEST,"invalid evidence fields");}
    private static ResponseStatusException conflict() {return new ResponseStatusException(HttpStatus.CONFLICT,"conflicting evidence event");}
}
