package com.wynk.codecontext.query;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Map;

/** Owner-scoped curation and weekly review measurements from an authorized review harness. */
@RestController
@RequestMapping("/api/admin/review-rules")
public class RuleCatalogueController {
    private final RuleCatalogueStore store;

    public RuleCatalogueController(RuleCatalogueStore store) {
        this.store=store;
    }

    public record Definition(String version,String title,String sourcePath) {}
    public record Precision(String version,LocalDate weekStart,String evidenceKey,int samples,int truePositives,int falsePositives) {}
    public record Retirement(String version,String evidenceKey) {}

    @PutMapping("/{key}")
    public Map<String,Object> create(@PathVariable String key,@RequestBody Definition definition,Authentication auth) {
        var team=adminTeam(auth);
        if (!identifier(key) || !identifier(definition.version) || definition.title==null || definition.title.isBlank()
                || definition.title.length()>160 || !relativePath(definition.sourcePath)) throw invalid();
        requireApplied(store.create(team,key,definition.version,definition.title,definition.sourcePath));
        return Map.of("ruleKey",key,"version",definition.version);
    }

    @PutMapping("/{key}/precision")
    public Map<String,Object> precision(@PathVariable String key,@RequestBody Precision sample,Authentication auth) {
        var team=adminTeam(auth);
        if (!identifier(key) || !identifier(sample.version) || !identifier(sample.evidenceKey)
                || sample.weekStart==null || sample.weekStart.getDayOfWeek()!=DayOfWeek.MONDAY
                || sample.weekStart.isBefore(LocalDate.ofEpochDay(0)) || sample.weekStart.isAfter(LocalDate.now(java.time.Clock.systemUTC()))
                || sample.samples<=0 || sample.truePositives<0 || sample.falsePositives<0
                || (long)sample.truePositives+sample.falsePositives>sample.samples) throw invalid();
        requireApplied(store.recordPrecision(team,key,sample.version,sample.weekStart.toString(),sample.evidenceKey,
                sample.samples,sample.truePositives,sample.falsePositives));
        return Map.of("ruleKey",key,"version",sample.version,"weekStart",sample.weekStart);
    }

    @PutMapping("/{key}/retirement")
    public Map<String,Object> retire(@PathVariable String key,@RequestBody Retirement retirement,Authentication auth) {
        var team=adminTeam(auth);
        if(!identifier(key) || !identifier(retirement.version) || !identifier(retirement.evidenceKey)) throw invalid();
        requireApplied(store.retire(team,key,retirement.version,retirement.evidenceKey));
        return Map.of("ruleKey",key,"version",retirement.version,"status","RETIRED");
    }

    private static String adminTeam(Authentication auth) {
        if(auth==null || auth.getAuthorities().stream().noneMatch(a -> "ROLE_ADMIN".equals(a.getAuthority())))
            throw new AccessDeniedException("rule curation requires the owning team's administrator");
        return auth.getName();
    }

    private static boolean identifier(String value) {
        return value!=null && value.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,127}");
    }

    private static boolean relativePath(String path) {
        return path!=null && path.length()<=256 && path.matches("[A-Za-z0-9_.-]+(/[A-Za-z0-9_.-]+)*")
                && java.util.Arrays.stream(path.split("/")).noneMatch(part -> part.equals(".") || part.equals(".."));
    }

    private static void requireApplied(boolean applied) {
        if(!applied) throw new ResponseStatusException(HttpStatus.CONFLICT,"rule revision or evidence unavailable");
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,"invalid rule evidence");
    }
}
