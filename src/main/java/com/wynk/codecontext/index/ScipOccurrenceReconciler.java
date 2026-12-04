package com.wynk.codecontext.index;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Merges SCIP reference occurrences with AST call-site evidence into the canonical
 * {@code semantic_call_*} model. Existing AST edges are retained; SCIP only adds or
 * enriches facts when identities and source ranges align.
 */
final class ScipOccurrenceReconciler {
    private ScipOccurrenceReconciler() {}

    static Result reconcile(JdbcTemplate jdbc, UUID repository, UUID generation, String commit) {
        List<Occurrence> occurrences = jdbc.query("""
            SELECT o.symbol_id,s.symbol_key,s.declaring_type,o.file_path,o.start_line,o.start_column,
                   o.end_line,o.end_column,o.roles
            FROM symbol_occurrences o
            JOIN semantic_symbols s ON s.id=o.symbol_id AND s.generation_id=o.generation_id
            WHERE o.generation_id=? AND s.symbol_kind='SCIP'
            ORDER BY o.file_path,o.start_line,o.start_column,s.symbol_key
            """, (rs, n) -> new Occurrence(
                rs.getLong(1), rs.getString(2), rs.getString(3), ScipJavaSymbol.normalizePath(rs.getString(4)),
                rs.getInt(5), rs.getInt(6), rs.getInt(7), rs.getInt(8), rs.getInt(9)), generation);

        if (occurrences.isEmpty()) {
            return new Result(0, 0, 0, List.of());
        }

        Map<Long, ScipJavaSymbol.Canonical> canonical = new HashMap<>();
        for (Occurrence occurrence : occurrences) {
            ScipJavaSymbol.parse(occurrence.symbolKey()).ifPresent(parsed -> canonical.put(occurrence.symbolId(), parsed));
        }

        List<CallSite> sites = jdbc.query("""
            SELECT id,file_path,start_line,end_line,caller_symbol_id,target_symbol_id,resolution_status,
                   caller_class,caller_method,declaring_type,resolved_signature,evidence
            FROM semantic_call_sites WHERE generation_id=?
            ORDER BY file_path,start_line,id
            """, (rs, n) -> new CallSite(
                rs.getLong(1), ScipJavaSymbol.normalizePath(rs.getString(2)), rs.getInt(3), rs.getInt(4),
                (Long) rs.getObject(5), (Long) rs.getObject(6), rs.getString(7),
                rs.getString(8), rs.getString(9), rs.getString(10), rs.getString(11), rs.getString(12)), generation);

        Map<String, List<CallSite>> sitesByFile = new HashMap<>();
        for (CallSite site : sites) {
            sitesByFile.computeIfAbsent(site.filePath(), ignored -> new ArrayList<>()).add(site);
        }

        Map<String, Long> astSymbols = new HashMap<>();
        jdbc.query("""
            SELECT symbol_key,id FROM semantic_symbols
            WHERE generation_id=? AND symbol_kind IN ('METHOD','CONSTRUCTOR','EXTERNAL_METHOD','EXTERNAL_CONSTRUCTOR')
            """, (org.springframework.jdbc.core.RowCallbackHandler) rs -> astSymbols.put(rs.getString(1), rs.getLong(2)), generation);

        List<Definition> definitions = new ArrayList<>();
        for (Occurrence occurrence : occurrences) {
            if (!ScipJavaSymbol.isDefinition(occurrence.roles())) continue;
            ScipJavaSymbol.Canonical parsed = canonical.get(occurrence.symbolId());
            if (parsed == null || !parsed.methodLike()) continue;
            Long astId = astSymbols.get(parsed.symbolKey());
            if (astId == null) {
                astId = ensureAstSymbol(jdbc, repository, generation, commit, parsed);
                astSymbols.put(parsed.symbolKey(), astId);
            }
            definitions.add(new Definition(occurrence, parsed, astId));
        }

        int enriched = 0;
        int created = 0;
        int unresolved = 0;
        Set<String> unresolvedKeys = new HashSet<>();
        Set<Long> enrichedSites = new HashSet<>();

        for (Occurrence occurrence : occurrences) {
            // Pure definitions are caller anchors only; references (including definition+use) reconcile.
            if (ScipJavaSymbol.isDefinition(occurrence.roles()) && (occurrence.roles() & ~0x1) == 0) continue;

            ScipJavaSymbol.Canonical target = canonical.get(occurrence.symbolId());
            if (target == null || !target.methodLike()) {
                unresolved++;
                unresolvedKeys.add(occurrence.symbolKey());
                continue;
            }

            int line = ScipJavaSymbol.astLine(occurrence.startLine());
            CallSite overlapping = findOverlap(sitesByFile.getOrDefault(occurrence.filePath(), List.of()), line);
            Definition enclosing = enclosingDefinition(definitions, occurrence.filePath(), occurrence.startLine(),
                    occurrence.startColumn());

            Long targetId = astSymbols.get(target.symbolKey());
            if (targetId == null) {
                targetId = ensureAstSymbol(jdbc, repository, generation, commit, target);
                astSymbols.put(target.symbolKey(), targetId);
            }

            if (overlapping != null) {
                if (enrichedSites.add(overlapping.id())) {
                    String evidence = overlapping.evidence() + "; SCIP_REF=" + occurrence.symbolKey()
                            + "; range=[" + occurrence.startLine() + ":" + occurrence.startColumn()
                            + "," + occurrence.endLine() + ":" + occurrence.endColumn() + "]";
                    jdbc.update("""
                        UPDATE semantic_call_sites SET evidence=?, confidence=GREATEST(confidence,0.9),
                          target_symbol_id=COALESCE(target_symbol_id,?), declaring_type=COALESCE(declaring_type,?),
                          resolved_signature=COALESCE(resolved_signature,?),
                          resolution_status=CASE WHEN resolution_status='RESOLVED' THEN resolution_status
                                                 WHEN ? IS NOT NULL THEN 'RESOLVED' ELSE resolution_status END
                        WHERE id=?
                        """, evidence, targetId, target.declaringType(), target.signature(), targetId, overlapping.id());
                    jdbc.update("""
                        UPDATE semantic_call_edges SET evidence=?, confidence=GREATEST(confidence,0.9),
                          target_symbol_id=COALESCE(target_symbol_id,?),
                          resolution_status=CASE WHEN resolution_status='RESOLVED' THEN resolution_status
                                                 WHEN ? IS NOT NULL THEN 'RESOLVED' ELSE resolution_status END
                        WHERE call_site_id=?
                        """, evidence, targetId, targetId, overlapping.id());
                    enriched++;
                }
                continue;
            }

            if (enclosing == null) {
                unresolved++;
                unresolvedKeys.add(occurrence.symbolKey());
                continue;
            }

            String invocation = target.display();
            String evidence = "SCIP_OCCURRENCE_RECONCILED; caller=" + enclosing.canonical().symbolKey()
                    + "; target=" + occurrence.symbolKey()
                    + "; range=[" + occurrence.startLine() + ":" + occurrence.startColumn()
                    + "," + occurrence.endLine() + ":" + occurrence.endColumn() + "]";
            Long callId = jdbc.queryForObject("""
                INSERT INTO semantic_call_sites(repository_id,generation_id,commit_sha,file_path,caller_class,caller_method,
                  start_line,end_line,invocation,declaring_type,resolved_signature,parameter_types,return_type,
                  resolution_status,evidence,confidence,extractor_version,caller_symbol_id,target_symbol_id)
                VALUES(?,?,?,?,?,?,?,?,?,?,?,'[]'::jsonb,NULL,'RESOLVED',?,0.9,?,?,?,?)
                RETURNING id
                """, Long.class, repository, generation, commit, occurrence.filePath(),
                    enclosing.canonical().declaringType(), enclosing.canonical().signature(),
                    line, line, invocation, target.declaringType(), target.signature(), evidence,
                    ScipJavaSymbol.analyzerLabel(), enclosing.astSymbolId(), targetId);
            jdbc.update("""
                INSERT INTO semantic_call_edges(repository_id,generation_id,call_site_id,caller_symbol_id,target_symbol_id,
                  resolution_status,evidence,confidence)
                VALUES(?,?,?,?,?,'RESOLVED',?,0.9)
                """, repository, generation, callId, enclosing.astSymbolId(), targetId, evidence);
            created++;
        }

        return new Result(enriched, created, unresolved, List.copyOf(unresolvedKeys.stream().sorted().limit(50).toList()));
    }

    private static CallSite findOverlap(List<CallSite> sites, int astLine) {
        CallSite best = null;
        for (CallSite site : sites) {
            if (site.startLine() <= astLine && site.endLine() >= astLine) {
                if (best == null || span(site) < span(best)) best = site;
            }
        }
        return best;
    }

    private static int span(CallSite site) {
        return Math.max(0, site.endLine() - site.startLine());
    }

    private static Definition enclosingDefinition(List<Definition> definitions, String file, int scipLine, int scipColumn) {
        Definition best = null;
        for (Definition definition : definitions) {
            Occurrence range = definition.occurrence();
            if (!range.filePath().equals(file)) continue;
            if (range.startLine() > scipLine || range.endLine() < scipLine) continue;
            if (range.startLine() == scipLine && range.startColumn() > scipColumn) continue;
            if (range.endLine() == scipLine && range.endColumn() < scipColumn) continue;
            if (best == null || tighter(range, best.occurrence())) best = definition;
        }
        return best;
    }

    private static boolean tighter(Occurrence candidate, Occurrence current) {
        int candidateSpan = (candidate.endLine() - candidate.startLine()) * 10_000
                + (candidate.endColumn() - candidate.startColumn());
        int currentSpan = (current.endLine() - current.startLine()) * 10_000
                + (current.endColumn() - current.startColumn());
        return candidateSpan < currentSpan;
    }

    private static Long ensureAstSymbol(JdbcTemplate jdbc, UUID repository, UUID generation, String commit,
                                       ScipJavaSymbol.Canonical canonical) {
        String kind = "CONSTRUCTOR".equals(canonical.kind()) ? "CONSTRUCTOR" : "METHOD";
        return jdbc.queryForObject("""
            INSERT INTO semantic_symbols(repository_id,generation_id,commit_sha,symbol_key,declaring_type,signature,symbol_kind,resolution_status)
            VALUES(?,?,?,?,?,?,?,'RESOLVED')
            ON CONFLICT(generation_id,symbol_key) DO UPDATE
              SET resolution_status=CASE WHEN semantic_symbols.resolution_status='RESOLVED'
                                         THEN semantic_symbols.resolution_status ELSE excluded.resolution_status END
            RETURNING id
            """, Long.class, repository, generation, commit, canonical.symbolKey(), canonical.declaringType(),
                canonical.signature(), kind);
    }

    record Result(int enrichedCallSites, int createdCallSites, int unresolvedReferences, List<String> sampleUnresolved) {}

    private record Occurrence(long symbolId, String symbolKey, String display, String filePath,
                              int startLine, int startColumn, int endLine, int endColumn, int roles) {}

    private record CallSite(long id, String filePath, int startLine, int endLine, Long callerSymbolId,
                            Long targetSymbolId, String resolutionStatus, String callerClass, String callerMethod,
                            String declaringType, String signature, String evidence) {}

    private record Definition(Occurrence occurrence, ScipJavaSymbol.Canonical canonical, long astSymbolId) {}
}
