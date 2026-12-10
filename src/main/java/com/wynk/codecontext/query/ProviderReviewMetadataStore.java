package com.wynk.codecontext.query;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Reads only previously ingested, policy-approved provider review metadata.
 * Empty by default until CCP-25 authorizes ingestion; never invents bodies.
 */
@Service
public class ProviderReviewMetadataStore {
    private final JdbcTemplate jdbc;

    public ProviderReviewMetadataStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<String, Object> fieldsAtHead(String team, UUID repositoryId, Long repositoryRevision, Long pullNumber,
                                            String headCommit, String kind) {
        if (team==null || team.isBlank() || repositoryId==null || repositoryRevision==null || pullNumber==null || pullNumber<1
                || headCommit==null || !headCommit.matches("[0-9a-f]{40}")) return Map.of();
        var rows = jdbc.queryForList("""
            SELECT m.field_key,m.field_value
            FROM provider_review_metadata m JOIN snapshot_pull_requests pr ON pr.repository_id=m.repository_id
              AND pr.repository_revision=m.repository_revision AND pr.pull_number=m.pull_number
            JOIN repositories r ON r.id=m.repository_id AND r.enabled AND r.configuration_revision=m.repository_revision
            JOIN team_repository_access a ON a.repository_id=r.id AND a.team=?
            WHERE m.repository_id=? AND m.repository_revision=? AND m.pull_number=? AND m.kind=?
              AND pr.head_commit=? AND m.evidence->>'headCommit'=pr.head_commit
            ORDER BY m.field_key
            """,team,repositoryId,repositoryRevision,pullNumber,kind,headCommit);
        var out = new LinkedHashMap<String,Object>();
        for (var row : rows) out.put(String.valueOf(row.get("field_key")).toLowerCase(java.util.Locale.ROOT),row.get("field_value"));
        return out;
    }
}
