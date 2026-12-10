package com.wynk.codecontext.query;

import com.wynk.codecontext.config.CodeContextProperties;
import com.wynk.codecontext.model.RepositoryRecord;
import com.wynk.codecontext.repo.RepositoryStore;
import com.wynk.codecontext.search.ZoektSearchService;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Shared text and semantic retrieval used by MCP tools.
 * Text search always resolves the TEXT-ready generation pointer.
 */
@Service
public class SearchQueries {
    private final ZoektSearchService zoekt;
    private final RepositoryStore repositories;
    private final JdbcTemplate jdbc;
    private final EmbeddingModel embeddings;
    private final CodeContextProperties props;
    private final JsonMapper json;

    public SearchQueries(ZoektSearchService zoekt, RepositoryStore repositories, JdbcTemplate jdbc,
                         @org.jspecify.annotations.Nullable EmbeddingModel embeddings, CodeContextProperties props, JsonMapper json) {
        this.zoekt = zoekt;
        this.repositories = repositories;
        this.jdbc = jdbc;
        this.embeddings = embeddings;
        this.props = props;
        this.json = json;
    }

    public String searchAllAccessible(String query) {
        requireZoekt();
        return zoekt.search(query);
    }

    public String searchRepository(String query, String repository, String commit) {
        requireZoekt();
        return zoekt.search(query, repository, commit);
    }

    /** Canonical multi-repository text search at optional per-repo revisions. */
    public String searchRepositories(String team, String query, List<String> repositoryKeys, String commit) throws Exception {
        requireZoekt();
        if (repositories == null) throw new IllegalStateException("repository store is required for scoped search");
        if (repositoryKeys == null || repositoryKeys.isEmpty()) {
            return zoekt.search(query);
        }
        if (repositoryKeys.size() > 100) {
            throw new IllegalArgumentException("search scope exceeds the configured repository limit");
        }
        var allowed = repositories.findAccessible(team);
        var selected = new ArrayList<RepositoryRecord>();
        for (String key : repositoryKeys) {
            var match = allowed.stream().filter(repo -> repo.key().equals(key)).findFirst()
                    .orElseThrow(() -> new SecurityException("repository not found or access denied"));
            selected.add(match);
        }
        var root = json.createObjectNode();
        var results = root.putArray("results");
        var errors = root.putArray("errors");
        int skipped = 0;
        for (RepositoryRecord repo : selected) {
            var revision = repositories.resolveGeneration(team, repo.id(), commit, RepositoryStore.Capability.TEXT);
            if (revision.isEmpty()) {
                skipped++;
                var entry = errors.addObject();
                entry.put("repository", repo.key());
                if (commit != null) entry.put("requestedCommit", commit);
                entry.put("status", "REVISION_UNAVAILABLE");
                continue;
            }
            var partial = json.readTree(zoekt.search(query, repo.key(), revision.get().commit()));
            for (var match : partial.path("results")) results.add(match.deepCopy());
            for (var error : partial.path("errors")) errors.add(error.deepCopy());
        }
        if (errors.isEmpty()) root.put("status", "COMPLETE");
        else if (results.isEmpty()) root.put("status", skipped == selected.size() ? "NOT_INDEXED" : "FAILED");
        else root.put("status", "PARTIAL");
        return json.writeValueAsString(root);
    }

    public List<Map<String, Object>> semanticSearch(String team, String query, RepositoryRecord scoped,
                                                    RepositoryStore.GenerationRevision revision, int limit) {
        if (query == null || query.isBlank()) throw new IllegalArgumentException("semantic search query is required");
        if (query.length() > 1024) throw new IllegalArgumentException("semantic search query exceeds 1024 characters");
        var space = com.wynk.codecontext.index.EmbeddingSpace.current(embeddings, props.embeddingDimensions());
        String scope = revision != null ? "g.id=?" : scoped != null ? "g.published AND r.id=?" : "g.published";
        var scopeArgs = new ArrayList<Object>();
        if (revision != null) scopeArgs.add(revision.generation());
        else if (scoped != null) scopeArgs.add(scoped.id());
        var staleArgs = new ArrayList<Object>(List.of(team, space.fingerprint()));
        staleArgs.addAll(scopeArgs);
        Integer stale = jdbc.queryForObject(
                "SELECT count(*) FROM index_generations g JOIN repositories r ON r.id=g.repository_id "
                        + "JOIN team_repository_access a ON a.repository_id=r.id AND a.team=? "
                        + "WHERE r.enabled AND g.embedding_fingerprint IS DISTINCT FROM ? AND (" + scope + ")",
                Integer.class, staleArgs.toArray());
        if (stale != null && stale > 0) {
            throw new IllegalStateException("semantic indexes require reindexing for the configured embedding model");
        }
        float[] vector = embeddings.embed(query);
        if (vector.length != props.embeddingDimensions()) {
            throw new IllegalStateException("embedding model dimension mismatch");
        }
        for (float value : vector) {
            if (!Float.isFinite(value)) throw new IllegalStateException("embedding model returned a non-finite vector");
        }
        String literal = "[" + String.join(",", java.util.stream.IntStream.range(0, vector.length)
                .mapToObj(i -> Float.toString(vector[i])).toList()) + "]";
        int n = Math.max(1, Math.min(limit, 50));
        // Prefer explicit concatenation: Java text blocks strip trailing whitespace before scope.
        String sql = "SELECT r.owner||'/'||r.name AS repository,g.commit_sha AS commit,c.file_path,c.symbol,c.start_line,c.end_line,c.content, "
                + "1-(c.embedding <=> ?::vector) AS similarity FROM code_chunks c JOIN index_generations g ON g.id=c.generation_id "
                + "JOIN repositories r ON r.id=g.repository_id JOIN team_repository_access a ON a.repository_id=r.id AND a.team=? "
                + "WHERE r.enabled AND c.embedding IS NOT NULL AND g.embedding_fingerprint=? AND (" + scope + ") "
                + "ORDER BY c.embedding <=> ?::vector, repository,c.file_path,c.start_line,c.end_line,c.symbol,c.id LIMIT ?";
        var args = new ArrayList<Object>(List.of(literal, team, space.fingerprint()));
        args.addAll(scopeArgs);
        args.add(literal);
        args.add(n + 1);
        var rows = jdbc.queryForList(sql, args.toArray());
        space.requireCurrent(embeddings);
        return rows;
    }

    private void requireZoekt() {
        if (zoekt == null) throw new IllegalStateException("text search service is unavailable");
    }
}
