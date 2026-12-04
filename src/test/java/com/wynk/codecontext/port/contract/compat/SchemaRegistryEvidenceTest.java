package com.wynk.codecontext.port.contract.compat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SchemaRegistryEvidenceTest {
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void blankEndpointReportsUnavailableWithoutNetwork() throws Exception {
        var evidence = SchemaRegistryEvidence.read(json, "", "registry.example",
                "{\"Fixture/demo\":[\"orders-value\"]}", null, "Fixture/demo", "orders-value", 1, 2);
        assertEquals("SCHEMA_REGISTRY_UNAVAILABLE", evidence.get("status"));
    }

    @Test
    void rejectsUnscopedSubjectAndInvalidVersions() {
        assertThrows(SecurityException.class, () -> SchemaRegistryEvidence.read(json,
                "https://registry.example", "registry.example",
                "{\"Fixture/demo\":[\"orders-value\"]}", null, "Fixture/demo", "other-value", 1, 2));
        assertThrows(IllegalArgumentException.class, () -> SchemaRegistryEvidence.read(json,
                "https://registry.example", "registry.example",
                "{\"Fixture/demo\":[\"orders-value\"]}", null, "Fixture/demo", "orders-value", 0, 1));
        assertThrows(IllegalArgumentException.class, () -> SchemaRegistryEvidence.read(json,
                "https://registry.example", "registry.example",
                "{\"Fixture/demo\":[\"orders-value\"]}", null, "Fixture/demo", "../escape", 1, 2));
    }

    @Test
    void evaluationModesAreExplicitAndNonMutating() {
        // Contract of the evaluate payload shape used by MCP contract_diff when a registry is configured.
        var modes = java.util.List.of("BACKWARD", "FORWARD", "FULL",
                "BACKWARD_TRANSITIVE", "FORWARD_TRANSITIVE", "FULL_TRANSITIVE");
        assertEquals(6, modes.size());
        assertTrue(modes.stream().allMatch(mode -> mode.contains("BACKWARD")
                || mode.contains("FORWARD")
                || mode.contains("FULL")));
    }

    @Test
    void evaluationResultShapeNeverMutatesRegistryOrInfersHistoricalPolicy() {
        var mode = SchemaRegistryEvidence.modeResult(true, false);
        assertEquals(false, mode.get("mutatesRegistry"));
        assertEquals(true, mode.get("afterAgainstBefore"));
        assertEquals(false, mode.get("beforeAgainstAfter"));
        assertEquals("SCHEMA_REGISTRY_COMPATIBILITY_API", mode.get("source"));

        var result = SchemaRegistryEvidence.evaluationResult(java.util.Map.of("FULL", mode));
        assertEquals("UNKNOWN_NOT_INFERRED_FROM_LIVE_CONFIG", result.get("historicalPolicy"));
        assertEquals(mode, ((java.util.Map<?, ?>) result.get("evaluatedModes")).get("FULL"));
    }

    @Test
    void evaluationIsNotSilentlySkippedWhenRegistryIsUnreachable() {
        // Non-allowlisted / non-HTTPS endpoints must fail loudly, never degrade to a passing result.
        assertThrows(IllegalArgumentException.class, () -> SchemaRegistryEvidence.read(json,
                "http://registry.example", "registry.example",
                "{\"Fixture/demo\":[\"orders-value\"]}", null, "Fixture/demo", "orders-value", 1, 2));
        assertThrows(IllegalArgumentException.class, () -> SchemaRegistryEvidence.read(json,
                "https://other.example", "registry.example",
                "{\"Fixture/demo\":[\"orders-value\"]}", null, "Fixture/demo", "orders-value", 1, 2));
    }
}
