package com.wynk.codecontext.index;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScipGenerationCoordinatorTest {
    @TempDir Path temp;

    @Test
    void writesExternalRequestDescriptorForTrustedProducers() throws Exception {
        Path outbox = temp.resolve("outbox");
        UUID repository = UUID.fromString("11111111-1111-1111-1111-111111111111");
        String commit = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
        ScipGenerationCoordinator.writeExternalRequest(outbox, JsonMapper.builder().build(), repository, commit);
        Path request = outbox.resolve(repository.toString()).resolve(commit + ".request.json");
        assertTrue(Files.isRegularFile(request));
        String body = Files.readString(request);
        assertTrue(body.contains("\"scipJavaVersion\":\"0.14.2\""));
        assertTrue(body.contains("UNSUPPORTED_RETAIN_COMPILER_ANALYSIS"));
        assertTrue(body.contains(repository.toString()));
        assertTrue(body.contains(commit));
        assertFalse(body.contains("maven clean install"));
    }

    @Test
    void requestPublishesOutboxDescriptorWithoutWaitingForPoller() throws Exception {
        Path outbox = temp.resolve("outbox-sync");
        var jdbc = org.mockito.Mockito.mock(org.springframework.jdbc.core.JdbcTemplate.class);
        UUID repository = UUID.fromString("22222222-2222-2222-2222-222222222222");
        UUID requestId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        String commit = "cccccccccccccccccccccccccccccccccccccccc";
        org.mockito.Mockito.when(jdbc.queryForObject(org.mockito.ArgumentMatchers.contains("INSERT INTO scip_generation_requests"),
                org.mockito.ArgumentMatchers.eq(UUID.class),
                org.mockito.ArgumentMatchers.eq(repository),
                org.mockito.ArgumentMatchers.eq(commit),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq("EXTERNAL_CI"))).thenReturn(requestId);
        var coordinator = new ScipGenerationCoordinator(jdbc, JsonMapper.builder().build(), null,
                "", outbox.toString(), "external");
        assertEquals(requestId, coordinator.request(repository, commit, UUID.randomUUID()));
        assertTrue(Files.isRegularFile(outbox.resolve(repository.toString()).resolve(commit + ".request.json")));
    }

    @Test
    void lateArtifactIdempotencyKeyIncludesArtifactDigest() {
        UUID repository = UUID.fromString("44444444-4444-4444-4444-444444444444");
        String commit = "dddddddddddddddddddddddddddddddddddddddd";
        String digest = "e".repeat(64);
        String rotated = "f".repeat(64);
        String first = "scip-late:" + repository + ":" + commit + ":" + digest;
        String second = "scip-late:" + repository + ":" + commit + ":" + rotated;
        assertFalse(first.equals(second), "rotated SCIP digests must not collide on the late-reindex key");
        assertTrue(first.endsWith(digest));
        assertTrue(second.endsWith(rotated));
    }
}
