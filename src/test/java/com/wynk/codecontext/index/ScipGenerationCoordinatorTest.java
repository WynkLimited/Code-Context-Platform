package com.wynk.codecontext.index;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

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
}
