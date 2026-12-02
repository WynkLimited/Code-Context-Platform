package com.wynk.codecontext.port.contract.compat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenApiDiffBundleTest {
    @TempDir Path temp;

    @Test
    void rejectsPathEscapeAndRemoteReferencesWithoutInvokingOasdiff() throws Exception {
        var json = JsonMapper.builder().build();
        Map<String, String> files = Map.of(
                "openapi.yaml", """
                        openapi: 3.0.0
                        info: {title: demo, version: 1.0.0}
                        paths:
                          /x:
                            get:
                              responses:
                                '200':
                                  content:
                                    application/json:
                                      schema:
                                        $ref: '../secret.yaml#/components/schemas/X'
                        """,
                "openapi-remote.yaml", """
                        openapi: 3.0.0
                        info: {title: demo, version: 1.0.0}
                        paths: {}
                        components:
                          schemas:
                            X:
                              $ref: 'https://example.com/schema.json'
                        """);
        // Missing executable short-circuits before bundling for blank executable.
        assertEquals("OASDIFF_UNAVAILABLE", OpenApiDiff.compare("", "", json,
                files::get, files::get, "openapi.yaml", 0).get("status"));

        Path tool = temp.resolve("fake-oasdiff");
        Files.writeString(tool, "#!/bin/sh\necho '[]'\n");
        tool.toFile().setExecutable(true);
        String digest = java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(tool)));

        var escape = OpenApiDiff.compare(tool.toString(), digest, json, files::get, files::get, "openapi.yaml", 0);
        assertEquals("OPENAPI_PATH_ESCAPE", escape.get("status"));

        var remote = OpenApiDiff.compare(tool.toString(), digest, json, path -> files.get("openapi-remote.yaml"),
                path -> files.get("openapi-remote.yaml"), "openapi-remote.yaml", 0);
        assertEquals("EXTERNAL_OR_UNSUPPORTED_REFERENCE", remote.get("status"));
    }

    @Test
    void materializesSplitSpecsForLocalRelativeReferences() throws Exception {
        var json = JsonMapper.builder().build();
        Map<String, String> files = Map.of(
                "api/openapi.yaml", """
                        openapi: 3.0.0
                        info: {title: demo, version: 1.0.0}
                        paths:
                          /money:
                            get:
                              responses:
                                '200':
                                  description: ok
                                  content:
                                    application/json:
                                      schema:
                                        $ref: '../schemas/money.yaml#/Money'
                        """,
                "schemas/money.yaml", """
                        Money:
                          type: object
                          properties:
                            amount: {type: integer}
                        """);
        Path tool = temp.resolve("fake-oasdiff");
        Files.writeString(tool, "#!/bin/sh\necho '[]'\nexit 0\n");
        tool.toFile().setExecutable(true);
        String digest = java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(tool)));
        var result = OpenApiDiff.compare(tool.toString(), digest, json, files::get, files::get, "api/openapi.yaml", 0);
        assertEquals("COMPARISON_COMPLETE", result.get("status"));
        assertEquals("SPLIT_SPEC_SNAPSHOT", result.get("referenceMode"));
        assertTrue(((Number) result.get("beforeFiles")).intValue() >= 2);
    }

    @Test
    void distinguishesCompatibleAndBreakingOasdiffExitCodesForSplitSpecs() throws Exception {
        var json = JsonMapper.builder().build();
        Map<String, String> files = Map.of(
                "api/openapi.yaml", """
                        openapi: 3.0.0
                        info: {title: demo, version: 1.0.0}
                        paths:
                          /money:
                            get:
                              responses:
                                '200':
                                  description: ok
                                  content:
                                    application/json:
                                      schema:
                                        $ref: '../schemas/money.yaml#/Money'
                        """,
                "schemas/money.yaml", """
                        Money:
                          type: object
                          properties:
                            amount: {type: integer}
                        """);
        Path compatible = temp.resolve("oasdiff-compatible");
        Files.writeString(compatible, "#!/bin/sh\necho '[]'\nexit 0\n");
        compatible.toFile().setExecutable(true);
        String compatibleDigest = java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(compatible)));
        var ok = OpenApiDiff.compare(compatible.toString(), compatibleDigest, json, files::get, files::get, "api/openapi.yaml", 0);
        assertEquals("COMPARISON_COMPLETE", ok.get("status"));
        assertTrue(((java.util.List<?>) ok.get("changes")).isEmpty());

        Path breaking = temp.resolve("oasdiff-breaking");
        Files.writeString(breaking, """
                #!/bin/sh
                echo '[{"id":"api-path-removed","text":"removed the path /money"}]'
                exit 1
                """);
        breaking.toFile().setExecutable(true);
        String breakingDigest = java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(breaking)));
        var broken = OpenApiDiff.compare(breaking.toString(), breakingDigest, json, files::get, files::get, "api/openapi.yaml", 0);
        assertEquals("BREAKING_CHANGES_REPORTED", broken.get("status"));
        assertEquals("SPLIT_SPEC_SNAPSHOT", broken.get("referenceMode"));
        assertTrue(broken.get("changes").toString().contains("api-path-removed"));
    }
}
