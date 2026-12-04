package com.wynk.codecontext.query;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ApprovedMetadataPolicyTest {
    @Test
    void withholdsProviderBodiesUntilPolicyApproval() {
        var policy = new ApprovedMetadataPolicy();
        var projected = policy.projectPullRequestMetadata(42L);
        assertEquals("PROVIDER_TEXT_WITHHELD", projected.get("status"));
        assertEquals(ApprovedMetadataPolicy.POLICY_MISSING, projected.get("reason"));
        assertEquals(42L, projected.get("pullNumber"));
        @SuppressWarnings("unchecked")
        var pull = (java.util.Map<String, Object>) projected.get("pull");
        assertEquals("WITHHELD", pull.get("status"));
        assertTrue(((java.util.List<?>) pull.get("approvedFields")).isEmpty());
        assertFalse(projected.toString().toLowerCase().contains("\"body\":\""));
    }

    @Test
    void withholdsIncidentLinksExplicitly() {
        var projected = new ApprovedMetadataPolicy().projectIncidentLinks("payments");
        assertEquals("PROVIDER_TEXT_WITHHELD", projected.get("status"));
        assertEquals("payments", projected.get("service"));
        @SuppressWarnings("unchecked")
        var incidents = (java.util.Map<String, Object>) projected.get("incidents");
        assertEquals("WITHHELD", incidents.get("status"));
    }

    @Test
    void enabledAllowlistWithoutStoreReportsUnavailableNotLeak() {
        var policy = new ApprovedMetadataPolicy(true, "title,author", "number", "state", "id", null);
        assertTrue(policy.enabled());
        var projected = policy.projectPullRequestMetadata(UUID.randomUUID(), 1L, 7L);
        assertEquals(ApprovedMetadataPolicy.CONTENT_UNAVAILABLE, projected.get("status"));
        @SuppressWarnings("unchecked")
        var pull = (Map<String, Object>) projected.get("pull");
        assertEquals("UNAVAILABLE", pull.get("status"));
        assertEquals(java.util.List.of("title", "author"), pull.get("approvedFields"));
        assertTrue(((Map<?, ?>) pull.get("values")).isEmpty());
    }
}
