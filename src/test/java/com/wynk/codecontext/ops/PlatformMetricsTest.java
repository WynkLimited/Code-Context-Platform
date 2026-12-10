package com.wynk.codecontext.ops;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PlatformMetricsTest {
    @Test void recordsIndexSearchAndMcpSignals() {
        var registry = new SimpleMeterRegistry();
        var metrics = new PlatformMetrics(registry);
        metrics.indexClaimed();
        metrics.indexSucceeded();
        metrics.indexFailed();
        metrics.leaseExpired(2);
        metrics.searchRequest();
        var sample = metrics.startMcp();
        metrics.recordMcp(sample, true);
        metrics.recordMcp(metrics.startMcp(), false, "history", "PARTIAL");
        metrics.recordMcp(metrics.startMcp(),false,"search","COMPLETE");
        metrics.dependencyFailure("zoekt");
        metrics.textBecameReady(java.time.Duration.ofSeconds(12));
        metrics.cleanupFailed();

        assertEquals(1.0, metrics.indexSucceededCount());
        assertEquals(1.0, metrics.indexFailedCount());
        assertEquals(1.0, metrics.searchRequestCount());
        assertEquals(3.0, metrics.mcpInvocationCount());
        assertEquals(1.0, metrics.mcpErrorCount());
        assertEquals(1.0, metrics.textReadyCount());
        assertNotNull(registry.find("ccp_index_jobs_claimed_total").counter());
        assertNotNull(registry.find("ccp_lease_expired_total").counter());
        assertEquals(2.0, registry.find("ccp_lease_expired_total").counter().count());
        assertNotNull(registry.find("ccp_cleanup_outbox_failed").counter());
        assertNotNull(registry.find("ccp_mcp_tool_latency_seconds").timer());
        assertEquals(1L,registry.get("ccp_mcp_success_latency_seconds").tag("tool","search").timer().count());
        assertNull(registry.find("ccp_mcp_success_latency_seconds").tag("tool","history").timer());
        assertNotNull(registry.find("ccp_mcp_tool_outcomes_total").tag("tool", "history").tag("outcome", "PARTIAL").counter());
        assertNotNull(registry.find("ccp_dependency_failures_total").tag("dependency", "zoekt").counter());
        assertNotNull(registry.find("ccp_push_to_text_ready_seconds").timer());
    }
}
