package com.wynk.codecontext.query;

import com.wynk.codecontext.repo.GitRepositoryManager;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * Resolves committed instruction/rule files applicable to changed paths at a pinned revision.
 * Deeper path-scoped files override shallower ones; evidence is path + commit + content digest.
 */
public final class ApplicableRulesResolver {
    private static final List<String> ROOT_CANDIDATES = List.of(
            "AGENTS.md",
            "CLAUDE.md",
            ".cursorrules",
            "CONTRIBUTING.md",
            ".github/copilot-instructions.md");
    private static final List<String> NESTED_NAMES = List.of("AGENTS.md", ".cursorrules", "CLAUDE.md");

    private final GitRepositoryManager git;

    public ApplicableRulesResolver(GitRepositoryManager git) {
        this.git = git;
    }

    public Map<String, Object> resolve(Path root, String commit, List<String> changedPaths) {
        var out = new LinkedHashMap<String, Object>();
        out.put("commit", commit);
        out.put("provenance", "COMMITTED_INSTRUCTION_FILES");
        if (changedPaths == null || changedPaths.isEmpty()) {
            out.put("status", "NO_CHANGED_PATHS");
            out.put("rules", List.of());
            return out;
        }
        var byPath = new LinkedHashMap<String, Map<String, Object>>();
        for (String candidate : ROOT_CANDIDATES) {
            readRule(root, commit, candidate, "", byPath);
        }
        for (String path : changedPaths) {
            if (path == null || path.isBlank() || path.contains("..")) continue;
            for (String directory : parentDirectories(path)) {
                for (String name : NESTED_NAMES) {
                    String candidate = directory.isEmpty() ? name : directory + "/" + name;
                    readRule(root, commit, candidate, directory, byPath);
                }
            }
        }
        var applicable = new ArrayList<Map<String, Object>>();
        for (String path : changedPaths) {
            if (path == null || path.isBlank()) continue;
            var matched = selectForPath(path, byPath);
            var row = new LinkedHashMap<String, Object>();
            row.put("path", path);
            row.put("rules", matched);
            row.put("status", matched.isEmpty() ? "NO_APPLICABLE_RULE" : "APPLICABLE_RULES");
            applicable.add(row);
        }
        out.put("status", byPath.isEmpty() ? "NO_INSTRUCTION_FILES" : "COMPLETE");
        out.put("catalogue", List.copyOf(byPath.values()));
        out.put("rules", applicable.subList(0, Math.min(100, applicable.size())));
        out.put("truncated", applicable.size() > 100);
        return out;
    }

    private void readRule(Path root, String commit, String candidate, String scopePrefix,
                          Map<String, Map<String, Object>> byPath) {
        if (byPath.containsKey(candidate)) return;
        try {
            String content = git.readFileAtRevision(root, commit, candidate, 262_144);
            if (content == null || content.isBlank()) return;
            var row = new LinkedHashMap<String, Object>();
            row.put("path", candidate);
            row.put("scopePrefix", scopePrefix == null ? "" : scopePrefix);
            row.put("bytes", content.getBytes(StandardCharsets.UTF_8).length);
            row.put("contentSha256", sha256(content));
            row.put("excerpt", excerpt(content));
            byPath.put(candidate, row);
        } catch (Exception missing) {
            // absent or unreadable instruction files are not applicable
        }
    }

    private static List<Map<String, Object>> selectForPath(String path, Map<String, Map<String, Object>> byPath) {
        String bestScope = null;
        Map<String, Object> best = null;
        var matches = new ArrayList<Map<String, Object>>();
        for (var entry : byPath.entrySet()) {
            String scope = String.valueOf(entry.getValue().getOrDefault("scopePrefix", ""));
            if (!scope.isEmpty() && !(path.equals(scope) || path.startsWith(scope + "/"))) continue;
            matches.add(entry.getValue());
            if (bestScope == null || scope.length() > bestScope.length()) {
                bestScope = scope;
                best = entry.getValue();
            }
        }
        if (best == null) return List.of();
        // deepest scope wins; include other same-depth root siblings only when scope is empty
        var selected = new ArrayList<Map<String, Object>>();
        for (var match : matches) {
            String scope = String.valueOf(match.getOrDefault("scopePrefix", ""));
            if (scope.equals(bestScope)) selected.add(match);
        }
        return selected;
    }

    private static List<String> parentDirectories(String path) {
        var dirs = new LinkedHashSet<String>();
        String normalized = path.replace('\\', '/');
        int idx = normalized.lastIndexOf('/');
        while (idx > 0) {
            dirs.add(normalized.substring(0, idx));
            normalized = normalized.substring(0, idx);
            idx = normalized.lastIndexOf('/');
        }
        return List.copyOf(dirs);
    }

    private static String excerpt(String content) {
        String trimmed = content.strip();
        return trimmed.length() <= 240 ? trimmed : trimmed.substring(0, 240);
    }

    private static String sha256(String content) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception failure) {
            throw new IllegalStateException("SHA-256 unavailable", failure);
        }
    }
}
