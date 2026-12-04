package com.wynk.codecontext.mcp;

import com.wynk.codecontext.repo.RepositoryStore;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Shared MCP result envelope for coverage, revision, truncation and provenance. */
public final class ToolResponses {
    private ToolResponses() {}

    public static Map<String, Object> envelope(String repository, RepositoryStore.GenerationRevision revision,
                                               String coverage, String provenance, boolean truncated, Object results) {
        var out = new LinkedHashMap<String, Object>();
        if (repository != null) out.put("repository", repository);
        if (revision != null) {
            out.put("commit", revision.commit());
            out.put("generation", revision.generation().toString());
            out.put("resolvedRevision", Map.of("commit", revision.commit(), "generation", revision.generation().toString()));
        }
        out.put("coverage", coverage == null ? "UNKNOWN" : coverage);
        out.put("provenance", provenance == null ? "PLATFORM" : provenance);
        out.put("truncated", truncated);
        out.put("results", results == null ? List.of() : results);
        return out;
    }

    /** Add the common response contract without discarding legacy fields. */
    public static Map<String, Object> mergeEnvelope(Map<String, Object> existing, String repository,
                                                    RepositoryStore.GenerationRevision revision,
                                                    String coverage, String provenance,
                                                    boolean truncated, Object results) {
        var out = new LinkedHashMap<String, Object>();
        if (existing != null) out.putAll(existing);
        envelope(repository, revision, coverage, provenance, truncated, results).forEach(out::put);
        return out;
    }

    public static Map<String, Object> unavailable(String repository, String reason) {
        var out = new LinkedHashMap<String, Object>();
        if (repository != null) out.put("repository", repository);
        out.put("coverage", reason == null ? "NOT_INDEXED" : reason);
        out.put("provenance", "PLATFORM");
        out.put("truncated", false);
        out.put("results", List.of());
        out.put("status", reason == null ? "NOT_INDEXED" : reason);
        return out;
    }

    public static <T> List<T> page(List<T> rows, int limit) {
        if (rows == null || rows.isEmpty()) return List.of();
        return rows.subList(0, Math.min(limit, rows.size()));
    }

    public static boolean truncated(List<?> rows, int limit) {
        return rows != null && rows.size() > limit;
    }
}
