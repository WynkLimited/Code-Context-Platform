package com.wynk.codecontext.index;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController @RequestMapping("/api/index-jobs")
public class JobController {
    private final JdbcTemplate jdbc; public JobController(JdbcTemplate j){jdbc=j;}
    @GetMapping("/{id}") public Object get(@PathVariable String id,Authentication auth){
        return jdbc.queryForList("""
SELECT j.id,j.commit_sha,j.requested_commit_sha,j.requested_ref,j.generation_id,j.generation_provenance_unverified,j.state,j.attempt,j.error,j.created_at,j.updated_at FROM index_jobs j
        JOIN repositories r ON r.id=j.repository_id JOIN team_repository_access a ON a.repository_id=r.id AND a.team=? WHERE r.enabled AND j.id=?""",auth.getPrincipal(),java.util.UUID.fromString(id)).stream().findFirst().orElseThrow();
    }
    @GetMapping("/readiness/{owner}/{name}")
    public Object readiness(@PathVariable String owner,@PathVariable String name,
            @RequestParam(defaultValue="0") long after,Authentication auth) {
        if(after<0)throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST,"readiness cursor must be nonnegative");
        var rows=jdbc.queryForList("""
            SELECT e.id,e.generation_id,g.commit_sha AS commit,e.capability,e.ready_at
            FROM generation_readiness_events e JOIN index_generations g ON g.id=e.generation_id
            JOIN repositories r ON r.id=g.repository_id AND r.enabled AND r.configuration_revision=g.repository_revision
            JOIN team_repository_access a ON a.repository_id=r.id AND a.team=?
            WHERE r.owner=? AND r.name=? AND e.id>? ORDER BY e.id LIMIT 101
            """,auth.getPrincipal(),owner,name,after);
        var results=rows.subList(0,Math.min(100,rows.size()));
        return java.util.Map.of("results",results,"hasMore",rows.size()>100,
                "next",results.isEmpty()?after:results.getLast().get("id"));
    }

    @GetMapping("/scip/{owner}/{name}/{commit}")
    public Object scipRequest(@PathVariable String owner,@PathVariable String name,
                              @PathVariable String commit,Authentication auth) {
        if(!org.eclipse.jgit.lib.ObjectId.isId(commit))
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST,"an exact 40-character Git commit is required");
        return jdbc.queryForList("""
            SELECT s.id,s.commit_sha,s.producer,s.state,s.attempt,s.artifact_sha256,s.dependency_fingerprint,
                   s.error,s.created_at,s.updated_at
            FROM scip_generation_requests s
            JOIN repositories r ON r.id=s.repository_id AND r.enabled
            JOIN team_repository_access a ON a.repository_id=r.id AND a.team=?
            WHERE r.owner=? AND r.name=? AND s.commit_sha=?
            """,auth.getPrincipal(),owner,name,commit.toLowerCase(java.util.Locale.ROOT))
                .stream().findFirst().orElseThrow();
    }

}
