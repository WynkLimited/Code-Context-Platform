package com.wynk.codecontext.query;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Projects only CCP-25-approved provider PR/issue/review/incident fields.
 * Until pilot policy records approve content sources, every surface is withheld
 * with an explicit status — never silent omission and never fabricated bodies.
 */
public final class ApprovedMetadataPolicy {
    public static final String POLICY_MISSING = "CCP_25_POLICY_MISSING";

    public Map<String, Object> projectPullRequestMetadata(Long pullNumber) {
        var out = new LinkedHashMap<String, Object>();
        out.put("status", "PROVIDER_TEXT_WITHHELD");
        out.put("reason", POLICY_MISSING);
        out.put("pullNumber", pullNumber);
        out.put("pull", withheld("title", "body", "labels", "author"));
        out.put("issues", withheld("number", "title", "body", "state"));
        out.put("reviews", withheld("state", "author", "submittedAt", "body"));
        out.put("incidents", withheld("id", "title", "severity", "link"));
        return out;
    }

    public Map<String, Object> projectIncidentLinks(String service) {
        var out = new LinkedHashMap<String, Object>();
        out.put("status", "PROVIDER_TEXT_WITHHELD");
        out.put("reason", POLICY_MISSING);
        out.put("service", service);
        out.put("incidents", withheld("id", "title", "severity", "link"));
        return out;
    }

    private static Map<String, Object> withheld(String... fields) {
        var row = new LinkedHashMap<String, Object>();
        row.put("status", "WITHHELD");
        row.put("approvedFields", java.util.List.of());
        row.put("withheldFields", java.util.List.of(fields));
        return row;
    }
}
