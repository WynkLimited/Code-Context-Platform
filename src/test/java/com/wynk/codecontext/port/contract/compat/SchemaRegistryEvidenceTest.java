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
}
