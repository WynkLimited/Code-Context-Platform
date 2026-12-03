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

    public Map<String, Object> pullFields(UUID repositoryId, Long repositoryRevision, Long pullNumber) {
        return read(repositoryId, repositoryRevision, pullNumber, "PULL");
    }

    public Map<String, Object> issueFields(UUID repositoryId, Long repositoryRevision, Long pullNumber) {
        return read(repositoryId, repositoryRevision, pullNumber, "ISSUE");
    }

    public Map<String, Object> reviewFields(UUID repositoryId, Long repositoryRevision, Long pullNumber) {
        return read(repositoryId, repositoryRevision, pullNumber, "REVIEW");
    }

    private Map<String, Object> read(UUID repositoryId, Long repositoryRevision, Long pullNumber, String kind) {
        if (repositoryId == null || repositoryRevision == null || pullNumber == null || pullNumber < 1) {
            return Map.of();
        }
        var rows = jdbc.queryForList("""
            SELECT field_key, field_value
            FROM provider_review_metadata
            WHERE repository_id=? AND repository_revision=? AND pull_number=? AND kind=?
            ORDER BY field_key
            """, repositoryId, repositoryRevision, pullNumber, kind);
        var out = new LinkedHashMap<String, Object>();
        for (var row : rows) {
            out.put(String.valueOf(row.get("field_key")).toLowerCase(), row.get("field_value"));
        }
        return out;
    }
}
