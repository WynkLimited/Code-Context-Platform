package com.wynk.codecontext.index;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Locale;
import java.util.UUID;

/** Fenced readiness and generation identity helpers shared by the indexing pipeline. */
public final class GenerationPublication {
    public enum Readiness { TEXT, SYMBOLS, CONTRACTS, EMBEDDINGS }

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    public GenerationPublication(JdbcTemplate jdbc, TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.transactions = transactions;
    }

    public UUID createGeneration(UUID repository, long revision, String commit, boolean isolated) {
        return jdbc.queryForObject("""
            INSERT INTO index_generations(repository_id,commit_sha,generation,repository_revision,isolated_snapshot)
            SELECT ?,?,coalesce(max(generation),0)+1,?,? FROM index_generations WHERE repository_id=?
            RETURNING id
            """, UUID.class, repository, commit, revision, isolated, repository);
    }

    public void publishReadiness(UUID repository, long revision, UUID generation,
                                 RepositoryIndexLeaseManager.Lease lease, Readiness capability) {
        transactions.executeWithoutResult(status -> {
            lease.fenceTransaction();
            requireConfiguration(repository, revision);
            markReadiness(generation, capability);
        });
    }

    public void markReadiness(UUID generation, Readiness capability) {
        String column = capability.name().toLowerCase(Locale.ROOT) + "_ready";
        if (jdbc.update("UPDATE index_generations SET " + column + "=true WHERE id=?", generation) != 1) {
            throw new IllegalStateException("generation disappeared before readiness publication");
        }
        jdbc.update("""
            INSERT INTO generation_readiness_events(generation_id,capability) VALUES(?,?)
            ON CONFLICT DO NOTHING
            """, generation, capability.name());
    }

    public void requireConfiguration(UUID repository, long revision) {
        var current = jdbc.query("SELECT configuration_revision FROM repositories WHERE id=? AND enabled FOR SHARE",
                (rs, n) -> rs.getLong(1), repository);
        if (current.isEmpty() || current.getFirst() != revision) {
            throw new IllegalStateException("repository configuration changed before publication");
        }
    }
}
