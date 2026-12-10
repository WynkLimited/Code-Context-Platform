package com.wynk.codecontext.query;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Projects only CCP-25-approved provider PR/issue/review/incident fields.
 * Default is fail-closed withhold. Enabling requires an explicit pilot policy
 * ({@code code-context.provider-metadata.enabled=true}) plus an allowlist;
 * bodies are never synthesized and unauthorized fields stay withheld.
 */
@Component
public class ApprovedMetadataPolicy {
    public static final String POLICY_MISSING = "CCP_25_POLICY_MISSING";
    public static final String CONTENT_UNAVAILABLE = "APPROVED_BUT_CONTENT_UNAVAILABLE";

    private final boolean enabled;
    private final Set<String> approvedPullFields;
    private final Set<String> approvedIssueFields;
    private final Set<String> approvedReviewFields;
    private final Set<String> approvedIncidentFields;
    private final ProviderReviewMetadataStore store;

    public ApprovedMetadataPolicy() {
        this(false, "", "", "", "", null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public ApprovedMetadataPolicy(
            @Value("${code-context.provider-metadata.enabled:false}") boolean enabled,
            @Value("${code-context.provider-metadata.approved-pull-fields:}") String pullFields,
            @Value("${code-context.provider-metadata.approved-issue-fields:}") String issueFields,
            @Value("${code-context.provider-metadata.approved-review-fields:}") String reviewFields,
            @Value("${code-context.provider-metadata.approved-incident-fields:}") String incidentFields,
            @org.springframework.beans.factory.annotation.Autowired(required = false) ProviderReviewMetadataStore store) {
        this.enabled = enabled;
        this.approvedPullFields = parse(pullFields);
        this.approvedIssueFields = parse(issueFields);
        this.approvedReviewFields = parse(reviewFields);
        this.approvedIncidentFields = parse(incidentFields);
        this.store = store;
    }

    @Value("${code-context.provider-metadata.approved-repositories:}")
    private String approvedRepositories="";

    public void acceptSignedPullFields(com.wynk.codecontext.model.RepositoryRecord repo,long revision,long pullNumber,
                                       String commit,java.util.UUID delivery,tools.jackson.databind.JsonNode pull) {
        if(!enabled || store==null || approvedPullFields.isEmpty()
                || !parse(approvedRepositories).contains(repo.key().toLowerCase(Locale.ROOT))) return;
        // The caller holds the repository row lock and the accepted PR state in the same transaction.
        var fields=new LinkedHashMap<String,String>();
        for(String name:approvedPullFields) {
            if(!name.equals("title") && !name.equals("body") && !name.equals("state")) continue;
            var value=pull.path(name);
            if(value.isTextual() && value.asText().length()<=8192 && value.asText().indexOf(0)<0)
                fields.put(name,value.asText());
        }
        store.replaceSignedPullFields(repo.id(),revision,pullNumber,commit,delivery,fields);
    }

    public Map<String, Object> projectPullRequestMetadata(Long pullNumber) {
        return projectPullRequestMetadata(null, null, pullNumber);
    }

    public Map<String,Object> projectPullRequestMetadata(String team,com.wynk.codecontext.model.RepositoryRecord repo,
                                                         Long revision,Long pullNumber,String headCommit) {
        if(enabled && !parse(approvedRepositories).contains(repo.key().toLowerCase(Locale.ROOT)))
            return withheldEnvelope(pullNumber,null,"REPOSITORY_POLICY_MISSING");
        return projectPullRequestMetadata(team,repo.id(),revision,pullNumber,headCommit);
    }

    public Map<String, Object> projectPullRequestMetadata(java.util.UUID repositoryId, Long repositoryRevision, Long pullNumber) {
        return projectPullRequestMetadata(null,repositoryId,repositoryRevision,pullNumber,null);
    }

    public Map<String, Object> projectPullRequestMetadata(String team,java.util.UUID repositoryId,Long repositoryRevision,
                                                          Long pullNumber,String headCommit) {
        if (!enabled) {
            return withheldEnvelope(pullNumber, null, POLICY_MISSING);
        }
        var out = new LinkedHashMap<String, Object>();
        out.put("status", store == null ? CONTENT_UNAVAILABLE : "POLICY_ENABLED");
        out.put("reason", store == null ? CONTENT_UNAVAILABLE : "CCP_25_ALLOWLIST");
        out.put("pullNumber", pullNumber);
        out.put("pull", projectGroup("pull", approvedPullFields, store == null ? Map.of()
                : store.fieldsAtHead(team,repositoryId,repositoryRevision,pullNumber,headCommit,"PULL")));
        out.put("issues", projectGroup("issues", approvedIssueFields, store == null ? Map.of()
                : store.fieldsAtHead(team,repositoryId,repositoryRevision,pullNumber,headCommit,"ISSUE")));
        out.put("reviews", projectGroup("reviews", approvedReviewFields, store == null ? Map.of()
                : store.fieldsAtHead(team,repositoryId,repositoryRevision,pullNumber,headCommit,"REVIEW")));
        out.put("incidents", projectGroup("incidents", approvedIncidentFields, Map.of()));
        return out;
    }

    public Map<String, Object> projectIncidentLinks(String service) {
        if (!enabled) {
            return withheldEnvelope(null, service, POLICY_MISSING);
        }
        var out = new LinkedHashMap<String, Object>();
        out.put("status", CONTENT_UNAVAILABLE);
        out.put("reason", CONTENT_UNAVAILABLE);
        out.put("service", service);
        out.put("incidents", projectGroup("incidents", approvedIncidentFields, Map.of()));
        return out;
    }

    public boolean enabled() {
        return enabled;
    }

    private Map<String, Object> withheldEnvelope(Long pullNumber, String service, String reason) {
        var out = new LinkedHashMap<String, Object>();
        out.put("status", "PROVIDER_TEXT_WITHHELD");
        out.put("reason", reason);
        if (pullNumber != null) out.put("pullNumber", pullNumber);
        if (service != null) out.put("service", service);
        out.put("pull", withheld(List.copyOf(approvedPullFields.isEmpty()
                ? List.of("title", "body", "labels", "author") : approvedPullFields)));
        out.put("issues", withheld(List.copyOf(approvedIssueFields.isEmpty()
                ? List.of("number", "title", "body", "state") : approvedIssueFields)));
        out.put("reviews", withheld(List.copyOf(approvedReviewFields.isEmpty()
                ? List.of("state", "author", "submittedAt", "body") : approvedReviewFields)));
        out.put("incidents", withheld(List.copyOf(approvedIncidentFields.isEmpty()
                ? List.of("id", "title", "severity", "link") : approvedIncidentFields)));
        return out;
    }

    private static Map<String, Object> projectGroup(String name, Set<String> approved, Map<String, Object> available) {
        var row = new LinkedHashMap<String, Object>();
        if (approved.isEmpty()) {
            row.put("status", "NO_APPROVED_FIELDS");
            row.put("approvedFields", List.of());
            row.put("withheldFields", List.of());
            return row;
        }
        var projected = new LinkedHashMap<String, Object>();
        var missing = new LinkedHashSet<String>();
        for (String field : approved) {
            if (available.containsKey(field) && available.get(field) != null) {
                projected.put(field, available.get(field));
            } else {
                missing.add(field);
            }
        }
        row.put("status", projected.isEmpty() ? "UNAVAILABLE" : (missing.isEmpty() ? "COMPLETE" : "PARTIAL"));
        row.put("approvedFields", List.copyOf(approved));
        row.put("withheldFields", List.of());
        row.put("unavailableFields", List.copyOf(missing));
        row.put("values", projected);
        row.put("group", name);
        return row;
    }

    private static Map<String, Object> withheld(List<String> fields) {
        var row = new LinkedHashMap<String, Object>();
        row.put("status", "WITHHELD");
        row.put("approvedFields", List.of());
        row.put("withheldFields", fields);
        return row;
    }

    private static Set<String> parse(String csv) {
        if (csv == null || csv.isBlank()) return Set.of();
        return Arrays.stream(csv.split(","))
                .map(String::strip)
                .filter(s -> !s.isEmpty())
                .map(s -> s.toLowerCase(Locale.ROOT))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }
}
