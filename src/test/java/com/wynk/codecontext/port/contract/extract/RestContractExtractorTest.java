package com.wynk.codecontext.port.contract.extract;

import com.wynk.codecontext.port.contract.ContractEntryMetadata;
import com.wynk.codecontext.port.contract.RepositoryContext;
import com.wynk.codecontext.port.contract.compat.CompatibilityModels.Compatibility;
import com.wynk.codecontext.port.contract.compat.ContractCompatibilityEngine;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RestContractExtractorTest {

    @TempDir
    Path root;

    @Test
    void extractsJaxRsServersAndMicroProfileClients() throws Exception {
        Files.createDirectories(root.resolve("src/main/java"));
        Files.writeString(root.resolve("src/main/java/CampaignResource.java"), """
                @Path("/campaigns")
                class CampaignResource {
                  @GET @Path("/{id}") Campaign get(String id) { return null; }
                }
                """);
        Files.writeString(root.resolve("src/main/java/CampaignClient.java"), """
                @RegisterRestClient
                @Path("/campaigns")
                interface CampaignClient {
                  @Path("/{id}") @GET Campaign get(String id);
                }
                """);
        var extractor = extractor();
        var repo = new RepositoryContext("o", "r", "a".repeat(40), "main", root);

        assertEquals("rest:r:GET:/campaigns/{id}", extractor.extractExports(repo).get(0).canonicalKey());
        assertEquals("rest:_:GET:/campaigns/{id}", extractor.extractImports(repo).get(0).canonicalKey());
        var export = extractor.extractExports(repo).get(0);
        assertEquals("EXPORT", export.metadata().get(ContractEntryMetadata.EXPORT_ROLE));
        assertTrue(export.metadata().containsKey(ContractEntryMetadata.STABLE_SYMBOL_ID));
        assertEquals("GET /campaigns/{id}", export.metadata().get(ContractEntryMetadata.RESOLVED_SIGNATURE));
    }

    @Test
    void parsesQuotedAndDifferentlyIndentedOpenApiPaths() throws Exception {
        Files.writeString(root.resolve("openapi.yaml"), """
                openapi: 3.0.3
                paths:
                    "/campaign/{id}":
                        get:
                            responses:
                                "200": { description: ok }
                """);
        var extractor = extractor();
        var repo = new RepositoryContext("o", "r", "a".repeat(40), "main", root);

        var export = extractor.extractExports(repo).get(0);
        assertEquals("rest:r:GET:/campaign/{id}", export.canonicalKey());
        assertTrue(export.metadata().get("signature").toString().startsWith("restOp{"),
                export.metadata().get("signature").toString());
    }

    @Test
    void resolvesOpenApiYamlRefsIntoRequestResponseAndParameterSchemas() throws Exception {
        Files.writeString(root.resolve("openapi.yaml"), """
                openapi: 3.0.3
                paths:
                  /campaign/{id}:
                    get:
                      parameters:
                        - name: id
                          in: path
                          required: true
                          schema:
                            type: string
                        - name: expand
                          in: query
                          required: false
                          schema:
                            type: boolean
                      responses:
                        "200":
                          content:
                            application/json:
                              schema:
                                $ref: "#/components/schemas/Campaign"
                  /campaign:
                    post:
                      requestBody:
                        content:
                          application/json:
                            schema:
                              $ref: "#/components/schemas/CampaignCreate"
                      responses:
                        "201":
                          content:
                            application/json:
                              schema:
                                $ref: "#/components/schemas/Campaign"
                components:
                  schemas:
                    Campaign:
                      type: object
                      required: [id]
                      properties:
                        id: { type: string }
                        name: { type: string }
                    CampaignCreate:
                      type: object
                      required: [name]
                      properties:
                        name: { type: string }
                        owner: { type: string }
                """);
        var repo = new RepositoryContext("o", "r", "a".repeat(40), "main", root);
        var exports = extractor().extractExports(repo);
        var get = exports.stream().filter(e -> e.canonicalKey().equals("rest:r:GET:/campaign/{id}")).findFirst().orElseThrow();
        var post = exports.stream().filter(e -> e.canonicalKey().equals("rest:r:POST:/campaign")).findFirst().orElseThrow();

        assertTrue(get.metadata().get("signature").toString().startsWith("restOp{"), get.metadata().get("signature").toString());
        assertTrue(get.metadata().get("signature").toString().contains("path:id:required:string"), get.metadata().toString());
        assertTrue(get.metadata().get("signature").toString().contains("query:expand:optional:boolean"), get.metadata().toString());
        assertTrue(get.metadata().get("signature").toString().contains("id:string:required"), get.metadata().toString());
        assertTrue(Boolean.TRUE.equals(get.metadata().get("schemaComplete")), get.metadata().toString());
        assertTrue(post.metadata().get("signature").toString().contains("name:string:required"), post.metadata().toString());
        assertTrue(post.metadata().get("requestSchema").toString().contains("name:string:required"), post.metadata().toString());
    }

    @Test
    void resolvesOpenApiJsonRefsIntoRequestResponseAndParameterSchemas() throws Exception {
        Files.writeString(root.resolve("openapi.json"), """
                {
                  "openapi": "3.0.3",
                  "paths": {
                    "/campaign/{id}": {
                      "get": {
                        "parameters": [
                          {"name":"id","in":"path","required":true,"schema":{"type":"string"}},
                          {"name":"expand","in":"query","required":false,"schema":{"type":"boolean"}}
                        ],
                        "responses": {
                          "200": {
                            "content": {
                              "application/json": {
                                "schema": {"$ref":"#/components/schemas/Campaign"}
                              }
                            }
                          }
                        }
                      }
                    },
                    "/campaign": {
                      "post": {
                        "requestBody": {
                          "content": {
                            "application/json": {
                              "schema": {"$ref":"#/components/schemas/CampaignCreate"}
                            }
                          }
                        },
                        "responses": {
                          "201": {
                            "content": {
                              "application/json": {
                                "schema": {"$ref":"#/components/schemas/Campaign"}
                              }
                            }
                          }
                        }
                      }
                    }
                  },
                  "components": {
                    "schemas": {
                      "Campaign": {
                        "type": "object",
                        "required": ["id"],
                        "properties": {
                          "id": {"type":"string"},
                          "name": {"type":"string"}
                        }
                      },
                      "CampaignCreate": {
                        "type": "object",
                        "required": ["name"],
                        "properties": {
                          "name": {"type":"string"},
                          "owner": {"type":"string"}
                        }
                      }
                    }
                  }
                }
                """);
        var repo = new RepositoryContext("o", "r", "a".repeat(40), "main", root);
        var exports = extractor().extractExports(repo);
        var get = exports.stream().filter(e -> e.canonicalKey().equals("rest:r:GET:/campaign/{id}")).findFirst().orElseThrow();
        var post = exports.stream().filter(e -> e.canonicalKey().equals("rest:r:POST:/campaign")).findFirst().orElseThrow();

        assertTrue(get.metadata().get("signature").toString().startsWith("restOp{"), get.metadata().get("signature").toString());
        assertTrue(get.metadata().get("signature").toString().contains("path:id:required:string"), get.metadata().toString());
        assertTrue(get.metadata().get("signature").toString().contains("query:expand:optional:boolean"), get.metadata().toString());
        assertTrue(get.metadata().get("signature").toString().contains("id:string:required"), get.metadata().toString());
        assertTrue(Boolean.TRUE.equals(get.metadata().get("schemaComplete")), get.metadata().toString());
        assertTrue(post.metadata().get("signature").toString().contains("name:string:required"), post.metadata().toString());
        assertTrue(post.metadata().get("requestSchema").toString().contains("name:string:required"), post.metadata().toString());
    }

    @Test
    void resolvesCrossFileOpenApiYamlRefsFromSameRepository() throws Exception {
        Files.createDirectories(root.resolve("schemas"));
        Files.writeString(root.resolve("schemas/catalog.yaml"), """
                components:
                  schemas:
                    CatalogItem:
                      type: object
                      required: [id]
                      properties:
                        id: { type: string }
                        name: { type: string }
                """);
        Files.writeString(root.resolve("openapi.yaml"), """
                openapi: 3.0.3
                paths:
                  /catalog/{id}:
                    get:
                      parameters:
                        - name: id
                          in: path
                          required: true
                          schema: { type: string }
                      responses:
                        "200":
                          content:
                            application/json:
                              schema:
                                $ref: "schemas/catalog.yaml#/components/schemas/CatalogItem"
                """);
        var exports = extractor().extractExports(new RepositoryContext("o", "r", "a".repeat(40), "main", root));
        assertEquals(1, exports.size());
        String signature = exports.get(0).metadata().get("signature").toString();
        assertTrue(signature.contains("id:string:required"), signature);
        assertTrue(signature.contains("name:string:optional"), signature);
        assertTrue(Boolean.TRUE.equals(exports.get(0).metadata().get("schemaComplete")), exports.get(0).metadata().toString());
    }

    @Test
    void nestedYamlRefSchemaEvolutionDetectsBreakingRequiredFieldAddition() throws Exception {
        Path beforeRoot = Files.createDirectories(root.resolve("before"));
        Path afterRoot = Files.createDirectories(root.resolve("after"));
        String baseYaml = """
                openapi: 3.0.3
                paths:
                  /campaign:
                    post:
                      requestBody:
                        content:
                          application/json:
                            schema:
                              $ref: "#/components/schemas/CampaignCreate"
                      responses:
                        "201":
                          content:
                            application/json:
                              schema:
                                $ref: "#/components/schemas/Campaign"
                components:
                  schemas:
                    Campaign:
                      type: object
                      required: [id]
                      properties:
                        id: { type: string }
                        detail:
                          $ref: "#/components/schemas/CampaignDetail"
                    CampaignDetail:
                      type: object
                      required: [title]
                      properties:
                        title: { type: string }
                        tag: { type: string }
                    CampaignCreate:
                      type: object
                      required: [name]
                      properties:
                        name: { type: string }
                        detail:
                          $ref: "#/components/schemas/CampaignDetail"
                """;
        Files.writeString(beforeRoot.resolve("openapi.yaml"), baseYaml);
        Files.writeString(afterRoot.resolve("openapi.yaml"), """
                openapi: 3.0.3
                paths:
                  /campaign:
                    post:
                      requestBody:
                        content:
                          application/json:
                            schema:
                              $ref: "#/components/schemas/CampaignCreate"
                      responses:
                        "201":
                          content:
                            application/json:
                              schema:
                                $ref: "#/components/schemas/Campaign"
                components:
                  schemas:
                    Campaign:
                      type: object
                      required: [id]
                      properties:
                        id: { type: string }
                        detail:
                          $ref: "#/components/schemas/CampaignDetail"
                    CampaignDetail:
                      type: object
                      required: [title]
                      properties:
                        title: { type: string }
                        tag: { type: string }
                    CampaignCreate:
                      type: object
                      required: [name, owner]
                      properties:
                        name: { type: string }
                        owner: { type: string }
                        detail:
                          $ref: "#/components/schemas/CampaignDetail"
                """);

        var before = extractor().extractExports(new RepositoryContext("o", "r", "a".repeat(40), "main", beforeRoot));
        var after = extractor().extractExports(new RepositoryContext("o", "r", "b".repeat(40), "main", afterRoot));
        assertEquals(1, before.size());
        assertEquals(1, after.size());
        String beforeSig = before.get(0).metadata().get("signature").toString();
        String afterSig = after.get(0).metadata().get("signature").toString();
        // Nested $ref leaves are flattened; when the parent property is optional, nested
        // required flags demote to optional so consumers are not falsely broken.
        assertTrue(beforeSig.contains("detail.title:string:optional"), beforeSig);
        assertTrue(beforeSig.contains("name:string:required"), beforeSig);
        assertTrue(afterSig.contains("owner:string:required"), afterSig);
        assertTrue(afterSig.contains("detail.title:string:optional"), afterSig);

        var change = new ContractCompatibilityEngine().compare(before, after).get(0);
        assertEquals(Compatibility.BREAKING, change.compatibility(), change.detail());
        assertTrue(change.detail().toLowerCase().contains("request"), change.detail());
    }

    @Test
    void resolvesConfigDerivedNestedYamlEndpoint() throws Exception {
        Files.createDirectories(root.resolve("src/main/resources"));
        Files.writeString(root.resolve("src/main/resources/application.yaml"), """
                api:
                  campaign:
                    base: /campaigns
                """);
        Files.createDirectories(root.resolve("src/main/java"));
        Files.writeString(root.resolve("src/main/java/CampaignResource.java"), """
                @RequestMapping("${api.campaign.base}")
                class CampaignResource { @GetMapping("/{id}") Object get() { return null; } }
                """);
        var repo = new RepositoryContext("o", "r", "a".repeat(40), "main", root);
        assertEquals("rest:r:GET:/campaigns/{id}", extractor().extractExports(repo).get(0).canonicalKey());
    }

    @Test
    void extractsGoAndPythonClientOperationsAsImports() throws Exception {
        Files.writeString(root.resolve("client.py"), "requests.get(\"https://catalog.internal/items/42\")");
        Files.writeString(root.resolve("client.go"), "http.Post(\"https://catalog.internal/orders\", \"application/json\", body)");
        var repo = new RepositoryContext("o", "r", "a".repeat(40), "main", root);

        assertEquals(java.util.Set.of("rest:_:GET:/items/42", "rest:_:POST:/orders"),
                extractor().extractImports(repo).stream()
                        .map(i -> i.canonicalKey()).collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void resolvesPlaceholderPathsAndJvmHttpClientWrappers() throws Exception {
        Files.createDirectories(root.resolve("src/main/resources"));
        Files.writeString(root.resolve("src/main/resources/application.properties"), "campaign.base=/campaigns\n");
        Files.createDirectories(root.resolve("src/main/kotlin"));
        Files.writeString(root.resolve("src/main/kotlin/CampaignResource.kt"), """
                @RequestMapping("${campaign.base}")
                class CampaignResource { @GetMapping("/{id}") fun get() = Unit }
                """);
        Files.createDirectories(root.resolve("src/main/java"));
        Files.writeString(root.resolve("src/main/java/CampaignClient.java"), """
                class CampaignClient {
                  void load() { webClient.get().uri("/campaigns/{id}"); }
                  void remove() { restTemplate.delete("/campaigns/{id}"); }
                }
                """);
        var repo = new RepositoryContext("o", "r", "a".repeat(40), "main", root);

        assertEquals(java.util.Set.of("rest:r:GET:/campaigns/{id}"), extractor().extractExports(repo)
                .stream().map(e -> e.canonicalKey()).collect(java.util.stream.Collectors.toSet()));
        assertEquals(java.util.Set.of("rest:_:GET:/campaigns/{id}", "rest:_:DELETE:/campaigns/{id}"),
                extractor().extractImports(repo).stream()
                        .map(i -> i.canonicalKey()).collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void resolvesJavaAndKotlinPathConstantsButSkipsDynamicAndUnknownValues() throws Exception {
        Files.createDirectories(root.resolve("src/main/java"));
        Files.writeString(root.resolve("src/main/java/CampaignResource.java"), """
                class CampaignResource {
                  private static final String PATH = "/campaigns/{id}";
                  @GetMapping(PATH) Object get() { return null; }
                }
                """);
        Files.createDirectories(root.resolve("src/main/kotlin"));
        Files.writeString(root.resolve("src/main/kotlin/CampaignResource.kt"), """
                const val PATH = "/campaigns/{id}"
                @GetMapping(PATH) fun get() = Unit
                @GetMapping(UNKNOWN_PATH) fun unknown() = Unit
                """);
        Files.writeString(root.resolve("src/main/java/Client.java"), """
                class Client { void load(String id) { webClient.get().uri("/campaigns/" + id); } }
                """);
        var repo = new RepositoryContext("o", "r", "a".repeat(40), "main", root);

        assertEquals(java.util.Set.of("rest:r:GET:/campaigns/{id}"), extractor().extractExports(repo)
                .stream().map(e -> e.canonicalKey()).collect(java.util.stream.Collectors.toSet()));
        assertTrue(extractor().extractImports(repo).isEmpty());
    }

    @Test
    void resolvesComposedJaxRsPathFromConstants() throws Exception {
        Files.createDirectories(root.resolve("src/main/java"));
        Files.writeString(root.resolve("src/main/java/CampaignResource.java"), """
                class CampaignResource {
                  static final String BASE = "/campaign";
                  static final String ID = "/{id}";
                  @GET @Path(BASE + ID) Campaign get(String id) { return null; }
                }
                """);
        var repo = new RepositoryContext("o", "r", "a".repeat(40), "main", root);
        assertEquals("rest:r:GET:/campaign/{id}",
                extractor().extractExports(repo).get(0).canonicalKey());
    }

    @Test
    void extractsTypeScriptFetchAndDotNetHttpClientOperationsAsImports() throws Exception {
        Files.writeString(root.resolve("client.ts"), "fetch(\"https://catalog.internal/items\", { method: \"DELETE\" })");
        Files.writeString(root.resolve("Client.cs"), "await httpClient.PostAsync(\"/orders\", content);");
        var repo = new RepositoryContext("o", "r", "a".repeat(40), "main", root);

        assertEquals(java.util.Set.of("rest:_:DELETE:/items", "rest:_:POST:/orders"),
                extractor().extractImports(repo).stream()
                        .map(i -> i.canonicalKey()).collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void extractsRustReqwestOperationsAsImports() throws Exception {
        Files.writeString(root.resolve("client.rs"), "client.patch(\"https://catalog.internal/items/7\").send().await;");
        var repo = new RepositoryContext("o", "r", "a".repeat(40), "main", root);

        assertEquals(java.util.Set.of("rest:_:PATCH:/items/7"), extractor().extractImports(repo)
                .stream().map(i -> i.canonicalKey()).collect(java.util.stream.Collectors.toSet()));
    }

    @Test
    void retainsTypedCallSitesAndEnvironmentVariantsForTheSameContract() throws Exception {
        Files.writeString(root.resolve("application-prod.yml"),"ledger:\n  url: http://ledger-service:8080\n");
        Files.writeString(root.resolve("application-staging.yml"),"ledger:\n  url: http://ledger-service:8081\n");
        Files.writeString(root.resolve("Client.java"),"""
            package fixture;
            import org.springframework.web.reactive.function.client.WebClient;
            class Client {
                private final WebClient transport=WebClient.builder().baseUrl("${ledger.url}").build();
                void fetch() { transport.get().uri("/items").retrieve(); }
                void refresh() { transport.get().uri("/items").retrieve(); }
            }
            """);
        var imports=extractor().extractImports(new RepositoryContext("fixture","clients","a".repeat(40),"main",root));
        var bound=imports.stream().filter(entry->entry.canonicalKey().equals("rest:ledger-service:GET:/items")).toList();
        assertEquals(4,bound.size());
        assertEquals(java.util.Set.of("prod","staging"),bound.stream().map(entry->entry.metadata().get("environment"))
                .collect(java.util.stream.Collectors.toSet()));
        assertEquals(java.util.Set.of("fixture.Client#fetch()","fixture.Client#refresh()"),bound.stream().map(entry->entry.metadata().get("callingMethod"))
                .collect(java.util.stream.Collectors.toSet()));
    }

    private static RestContractExtractor extractor() {
        return new RestContractExtractor(JsonMapper.builder().build());
    }
}
