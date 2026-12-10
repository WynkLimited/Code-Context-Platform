package com.wynk.codecontext.query;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Curated rule catalogue with owner, version and precision sample evidence. */
@Service
public class RuleCatalogueStore {
    private final JdbcTemplate jdbc;

    public RuleCatalogueStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<String, Object> snapshot(int limit) {
        int maximum = Math.max(1, Math.min(100, limit));
        var rows = jdbc.queryForList("""
            SELECT rule_key, owner, version, title, status, source_path,
                   precision_samples, precision_true_positives, precision_false_positives,
                   evidence->>'precisionWeek' AS precision_week, evidence->>'precisionSource' AS precision_source,
                   updated_at
            FROM rule_catalogue
            ORDER BY rule_key
            LIMIT ?
            """, maximum + 1);
        var page = rows.subList(0, Math.min(maximum, rows.size()));
        var projected = new ArrayList<Map<String, Object>>();
        for (var row : page) {
            projected.add(project(row));
        }
        var out = new LinkedHashMap<String, Object>();
        out.put("status", projected.isEmpty() ? "EMPTY" : "COMPLETE");
        out.put("provenance", "RULE_CATALOGUE");
        out.put("truncated", rows.size() > maximum);
        out.put("rules", projected);
        return out;
    }

    public Map<String, Object> lookup(String ruleKey) {
        if (ruleKey == null || ruleKey.isBlank() || ruleKey.length() > 256) {
            throw new IllegalArgumentException("invalid rule key");
        }
        var rows = jdbc.queryForList("""
            SELECT rule_key, owner, version, title, status, source_path,
                   precision_samples, precision_true_positives, precision_false_positives,
                   evidence->>'precisionWeek' AS precision_week, evidence->>'precisionSource' AS precision_source,
                   updated_at
            FROM rule_catalogue WHERE rule_key=?
            """, ruleKey);
        if (rows.isEmpty()) {
            return Map.of("status", "NOT_FOUND", "ruleKey", ruleKey, "provenance", "RULE_CATALOGUE");
        }
        var out = new LinkedHashMap<String, Object>();
        out.put("status", "FOUND");
        out.put("provenance", "RULE_CATALOGUE");
        out.put("rule", project(rows.getFirst()));
        return out;
    }

    public boolean create(String team,String key,String version,String title,String sourcePath) {
        return jdbc.update("""
            INSERT INTO rule_catalogue(rule_key,owner,version,title,status,source_path)
            VALUES(?,?,?,?,'ACTIVE',?)
            ON CONFLICT(rule_key) DO UPDATE SET rule_key=excluded.rule_key
            WHERE rule_catalogue.owner=excluded.owner AND rule_catalogue.version=excluded.version
              AND rule_catalogue.title=excluded.title AND rule_catalogue.source_path=excluded.source_path
            """,key,team,version,title,sourcePath)==1;
    }

    public boolean recordPrecision(String team,String key,String version,String week,String source,
                                   int samples,int truePositives,int falsePositives) {
        return jdbc.update("""
            UPDATE rule_catalogue SET precision_samples=?,precision_true_positives=?,precision_false_positives=?,
                   evidence=evidence||jsonb_build_object('precisionWeek',?::text,'precisionSource',?::text),updated_at=now()
            WHERE owner=? AND rule_key=? AND version=? AND status='ACTIVE' AND (
                coalesce(evidence->>'precisionWeek','')<? OR
                (evidence->>'precisionWeek'=? AND evidence->>'precisionSource'=?
                 AND precision_samples=? AND precision_true_positives=? AND precision_false_positives=?))
            """,samples,truePositives,falsePositives,week,source,team,key,version,week,week,source,
                samples,truePositives,falsePositives)==1;
    }

    public boolean retire(String team,String key,String version,String reason) {
        return jdbc.update("""
            UPDATE rule_catalogue SET status='RETIRED',
                   evidence=evidence||jsonb_build_object('retirementEvidence',?::text),updated_at=now()
            WHERE owner=? AND rule_key=? AND version=?
              AND (status IN ('ACTIVE','DISABLED') OR (status='RETIRED' AND evidence->>'retirementEvidence'=?))
            """,reason,team,key,version,reason)==1;
    }

    private static Map<String, Object> project(Map<String, Object> row) {
        int samples = ((Number) row.get("precision_samples")).intValue();
        int tp = ((Number) row.get("precision_true_positives")).intValue();
        int fp = ((Number) row.get("precision_false_positives")).intValue();
        var out = new LinkedHashMap<String, Object>();
        out.put("ruleKey", row.get("rule_key"));
        out.put("owner", row.get("owner"));
        out.put("version", row.get("version"));
        out.put("title", row.get("title"));
        out.put("status", row.get("status"));
        out.put("sourcePath", row.get("source_path"));
        out.put("precisionSamples", samples);
        out.put("precisionTruePositives", tp);
        out.put("precisionFalsePositives", fp);
        int judged = tp + fp;
        out.put("judgedSamples", judged);
        out.put("precision", judged == 0 ? null : (double) tp / judged);
        out.put("precisionEvidence", judged < 20 ? "INSUFFICIENT_SAMPLES" : "MEASURED");
        out.put("lifecycle", row.get("status"));
        out.put("precisionWeek", row.get("precision_week"));
        out.put("precisionEvidenceKey", row.get("precision_source"));
        out.put("updatedAt", row.get("updated_at") == null ? null : row.get("updated_at").toString());
        return out;
    }

    public List<Map<String, Object>> hintsForPaths(String team,List<String> paths) {
        if (paths == null || paths.isEmpty()) return List.of();
        var active = jdbc.queryForList("""
            SELECT rule_key, owner, version, title, status, source_path,
                   precision_samples, precision_true_positives, precision_false_positives,
                   evidence->>'precisionWeek' AS precision_week, evidence->>'precisionSource' AS precision_source,
                   updated_at
            FROM rule_catalogue
            WHERE owner=? AND status='ACTIVE' AND source_path IS NOT NULL
            ORDER BY rule_key
            LIMIT 200
            """,team);
        var hints = new ArrayList<Map<String, Object>>();
        for (var rule : active) {
            String source = (String) rule.get("source_path");
            if (source == null || source.isBlank()) continue;
            boolean match = paths.stream().anyMatch(path -> path != null && (path.equals(source) || path.startsWith(trimFile(source))));
            if (!match) continue;
            hints.add(project(rule));
            if (hints.size() >= 50) break;
        }
        return hints;
    }

    private static String trimFile(String sourcePath) {
        int slash = sourcePath.lastIndexOf('/');
        return slash < 0 ? "" : sourcePath.substring(0, slash + 1);
    }
}
