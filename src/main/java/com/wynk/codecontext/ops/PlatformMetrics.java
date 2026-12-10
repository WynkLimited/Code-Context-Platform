package com.wynk.codecontext.ops;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** Domain Micrometer meters for indexing, search, MCP and cleanup signals. */
@Component
public class PlatformMetrics {
    private static final Set<String> OUTCOMES = Set.of(
            "COMPLETE", "PARTIAL", "INCOMPLETE", "ERROR", "UNAVAILABLE", "NO_MATCHES", "FAILED");
    private static final Set<String> DEPENDENCIES = Set.of(
            "zoekt", "postgres", "embeddings", "schema_registry", "github", "analyzer");

    private final MeterRegistry registry;
    private final Counter indexClaimed;
    private final Counter indexSucceeded;
    private final Counter indexFailed;
    private final Counter leaseExpired;
    private final Counter searchRequests;
    private final Counter mcpInvocations;
    private final Counter mcpErrors;
    private final Counter cleanupFailed;
    private final Counter textReady;
    private final Timer mcpLatency;
    private final Timer textReadyLag;

    public PlatformMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.indexClaimed = Counter.builder("ccp_index_jobs_claimed_total").register(registry);
        this.indexSucceeded = Counter.builder("ccp_index_jobs_succeeded_total").register(registry);
        this.indexFailed = Counter.builder("ccp_index_jobs_failed_total").register(registry);
        this.leaseExpired = Counter.builder("ccp_lease_expired_total").register(registry);
        this.searchRequests = Counter.builder("ccp_search_requests_total").register(registry);
        this.mcpInvocations = Counter.builder("ccp_mcp_tool_invocations_total").register(registry);
        this.mcpErrors = Counter.builder("ccp_mcp_tool_errors_total").register(registry);
        this.cleanupFailed = Counter.builder("ccp_cleanup_outbox_failed").register(registry);
        this.textReady = Counter.builder("ccp_text_ready_total").register(registry);
        this.mcpLatency = Timer.builder("ccp_mcp_tool_latency_seconds").register(registry);
        this.textReadyLag = Timer.builder("ccp_push_to_text_ready_seconds")
                .serviceLevelObjectives(Duration.ofSeconds(15),Duration.ofSeconds(30),Duration.ofSeconds(60),Duration.ofSeconds(120))
                .publishPercentileHistogram().register(registry);
    }

    public void indexClaimed() { indexClaimed.increment(); }
    public void indexSucceeded() { indexSucceeded.increment(); }
    public void indexFailed() { indexFailed.increment(); }
    public void leaseExpired(int count) { if (count > 0) leaseExpired.increment(count); }
    public void searchRequest() { searchRequests.increment(); }
    public void cleanupFailed() { cleanupFailed.increment(); }

    public Timer.Sample startMcp() { return Timer.start(registry); }

    public void recordMcp(Timer.Sample sample, boolean error) {
        recordMcp(sample, error, "unspecified", error ? "ERROR" : "COMPLETE");
    }

    public void recordMcp(Timer.Sample sample, boolean error, String tool, String outcome) {
        if (sample != null) sample.stop(mcpLatency);
        mcpInvocations.increment();
        if (error) mcpErrors.increment();
        String toolLabel = sanitizeTool(tool);
        String outcomeLabel = sanitizeOutcome(error ? "ERROR" : outcome);
        if (sample!=null && ("COMPLETE".equals(outcomeLabel) || "NO_MATCHES".equals(outcomeLabel))) {
            sample.stop(Timer.builder("ccp_mcp_success_latency_seconds")
                    .tag("tool",toolLabel)
                    .serviceLevelObjectives(Duration.ofMillis(100),Duration.ofMillis(200),Duration.ofMillis(300),Duration.ofSeconds(1))
                    .publishPercentileHistogram().register(registry));
        }
        Counter.builder("ccp_mcp_tool_outcomes_total")
                .tag("tool", toolLabel)
                .tag("outcome", outcomeLabel)
                .register(registry)
                .increment();
    }

    public void dependencyFailure(String dependency) {
        Counter.builder("ccp_dependency_failures_total")
                .tag("dependency", sanitizeDependency(dependency))
                .register(registry)
                .increment();
    }

    public void textBecameReady(Duration lag) {
        textReady.increment();
        if (lag != null && !lag.isNegative()) {
            textReadyLag.record(lag.toMillis(), TimeUnit.MILLISECONDS);
        }
    }

    public double indexSucceededCount() { return indexSucceeded.count(); }
    public double indexFailedCount() { return indexFailed.count(); }
    public double searchRequestCount() { return searchRequests.count(); }
    public double mcpInvocationCount() { return mcpInvocations.count(); }
    public double mcpErrorCount() { return mcpErrors.count(); }
    public double textReadyCount() { return textReady.count(); }

    private static String sanitizeTool(String tool) {
        if (tool == null || tool.isBlank()) return "unspecified";
        String normalized = tool.trim().toLowerCase(Locale.ROOT).replace('-', '_');
        if (normalized.length() > 64 || !normalized.matches("[a-z0-9_]+")) return "other";
        return normalized;
    }

    private static String sanitizeOutcome(String outcome) {
        if (outcome == null || outcome.isBlank()) return "INCOMPLETE";
        String normalized = outcome.trim().toUpperCase(Locale.ROOT);
        if (OUTCOMES.contains(normalized)) return normalized;
        if (normalized.contains("PARTIAL")) return "PARTIAL";
        if (normalized.contains("INCOMPLETE") || normalized.contains("NOT_INDEXED") || normalized.contains("NOT_READY") || normalized.contains("DISABLED")
                || normalized.contains("UNAVAILABLE") || normalized.contains("STALE"))
            return "UNAVAILABLE";
        if (normalized.contains("FAIL") || normalized.contains("ERROR")) return "FAILED";
        if (normalized.contains("NO_MATCH")) return "NO_MATCHES";
        if (normalized.contains("COMPLETE") || normalized.contains("READY") || normalized.contains("AVAILABLE"))
            return "COMPLETE";
        return "INCOMPLETE";
    }

    private static String sanitizeDependency(String dependency) {
        if (dependency == null || dependency.isBlank()) return "other";
        String normalized = dependency.trim().toLowerCase(Locale.ROOT);
        return DEPENDENCIES.contains(normalized) ? normalized : "other";
    }
}
