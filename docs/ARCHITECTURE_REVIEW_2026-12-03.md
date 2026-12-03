# Architecture review: Universal Code Context Platform

This is a record of an architecture review chat held on December 3, 2026. The codebase was reviewed at commit `6d06f09` on branch `codex/production-context-evolution`, against the Universal Code Context Platform high-level design (HLD) dated November 24, 2026.

**Contents**

1. [Production gap assessment and plan](#1-production-gap-assessment-and-plan)
2. [Status of the scip-java integration](#2-status-of-the-scip-java-integration)
3. [How service-to-service discovery works today](#3-how-service-to-service-discovery-works-today)
4. [Recommended design for HTTP links between services](#4-recommended-design-for-http-links-between-services)

---

## 1. Production gap assessment and plan

> **Question:** Act as a Principal Software Architect and Senior Production Engineering Lead. Evaluate the existing codebase against the complete PRD / HLD, identify all remaining development and production-readiness gaps, and create a plan with a list of tasks that solves each building block of the PRD / HLD so that the application becomes production ready.

**The platform is not production-ready, and the team's own NO-GO verdict is correct.** The plumbing is real and well tested on fixtures: 408 tests pass in hosted CI, including 19 integration tests against real PostgreSQL, Zoekt, Ollama and authenticated MCP. But measured against the full HLD, about **30 of 94 requirements are functionally complete and 24 are verified**. Five P0 defects in correctness, security and deployment block any real pilot.

The repo already has a thorough assessment from December 3: `docs/PRD_COVERAGE_MATRIX.md`, which has 94 rows, and `docs/DEVELOPMENT_BACKLOG.md`, which has 25 tasks numbered CCP-01 to CCP-25. Its main claims were spot-checked against the code and hold up. The review also found **eight gaps it misses or understates**. The plan below keeps the existing CCP numbers and adds new tasks marked **NEW**.

### What was confirmed in the code

- **Search can report "COMPLETE" without searching anything.** In `ZoektSearchService.search`, a repo with no default generation is skipped silently. The status is then computed only from the error list, so `COMPLETE` comes back even when nothing was searched. This breaks tool design rule 5, "never fail silently".
- **New pushes are not searchable quickly.** For the default branch, `IndexingService` writes the Zoekt text index only after embeddings and Graphify finish (around lines 294–307). One slow analyzer therefore blocks text search, which breaks the "searchable within a minute" goal. Obsolete shards are deleted right after publication (line 347), so older commits stop being searchable.
- **`neighbors` is incomplete.** It takes no `direction` or `hops` arguments, and it only walks structural and semantic call edges. Contract and runtime links are not traversed.
- **Results are cut off without saying so.** `symbolRows` and `neighborRows` stop at 100 and 200 rows with no truncation flag. `symbol` uses `ILIKE '%x%'`, which cannot use the only index on `code_nodes` (a full-text index), so lookups scan the table.
- **The Kubernetes package cannot start.** `deploy/k8s/app.yaml` mounts a `scip-inbox` volume claim that `storage.yaml` never defines. It also mounts a temporary `scip-outbox` directory that nothing else writes to.
- **CI has no security scanning.** There is no SAST, dependency scan, secret scan, image scan, SBOM, image signing or coverage gate, and no workflow that publishes a release image.

### Gaps the existing backlog misses

1. **No performance guardrails on the query path.** There is no database connection-pool sizing and no SQL statement timeout, and tools have no deadline. Zoekt is allowed a 5-second wall time against an HLD target of 300 ms at p95.
2. **The tool layer contains the queries.** `CodeContextTools` (782 lines) holds raw SQL, and `IndexingService` (861 lines) runs every indexing stage, both written as dense one-line code. HLD principle 4 says tools should be thin layers over shared queries. Fixing the P0 bugs inside these files is risky.
3. **Duplicate tools with different behaviour.** The server exposes 15 tools; the HLD defines 10. Five legacy duplicates (`search_code`, `read_file`, `find_symbol`, `get_neighbors`, `impact_analysis`) behave differently from their replacements. For example, `get_neighbors` reads the default branch without checking that the symbol layer is ready.
4. **Supply chain.** Base images are pinned by tag rather than digest. The runtime uses a full JDK and bundles git, Python, kotlinc and Graphify in one image. There are no scans and no signing.
5. **Single points of failure everywhere.** The app, PostgreSQL, Zoekt and Ollama each run as one replica. The app uses a Recreate rollout. There are no pod disruption budgets, no PostgreSQL high availability and no environment overlays.
6. **Indexes that don't fit the queries.** Symbol lookups need a trigram index. The single global vector index will lose recall when filtered by generation and team.
7. **Conflicting documentation.** Root files (`PRODUCTION_READINESS_MATRIX.md`, `IMPLEMENTATION_REPORT.md`, `KNOWN_LIMITATIONS.md`) describe November states that contradict the December 3 report. There is a 127 KB ledger, and nine doc edits plus the backlog file are uncommitted.
8. **Language scope beyond Java/Maven is undecided.** The HLD lists this as an open question, and nothing in the plan tracks it.

### Status by building block

| HLD building block | Status | Main gap |
|---|---|---|
| Event sources (push, PR, deploy, traces, history) | Partial | Five-source inventory undecided; real GitHub not certified |
| Indexing pipeline | Partial | Text waits for slow stages; duplicate work; no re-index on indexer upgrade |
| L1 Text index | Incorrect | Silent COMPLETE; old commits lose their shards |
| L2 Symbol graph | Partial | Uneven roles, signatures and provenance; no stack-line → method lookup |
| L3 Contracts and cross-repo impact | Partial | No mixed multi-hop walk; no field-level consumer evidence |
| L4 Runtime overlay | Partial | Traffic not matched to static edges; no last-good-deploy selection |
| L5 Semantic (conditional) | Mostly done | No hybrid/reranker, correctly gated on the benchmark |
| L6 History and ownership | Partial | No symbol history; no PR, issue or incident links |
| L7 Rules and conventions | Missing | Nothing implemented |
| Data model (snapshots, overlays) | Partial | No first-class parent snapshot or version manifest |
| MCP serving and tool rules | Partial | Inconsistent provenance, bounds, errors and revision disclosure |
| Security | Good base, not certified | Real IdP rotation, Kotlin isolation, supply chain |
| Evaluation | Missing | No benchmark corpus or scorers |
| Observability and SLOs | Partial | Push-to-search and per-tool success latency not measured |
| Deployment and recovery | Blocking | Broken volume claim; no staging; no whole-environment restore |

### Task plan

Each task shows priority, size (S/M/L) and source: an existing CCP number or NEW.

#### Phase 0: Scope and baseline (start now, in parallel)

- **T0.1 Pilot scope record**: P1, S, CCP-25. Owners pick the pilot repos (one shared library, two consumers, one Kafka producer/consumer pair), the event sources, build systems, deploy feed, history and incident data policy, SLO targets, and RPO/RTO. *Done when there is a dated, signed scope record.*
- **T0.2 Benchmark harness on synthetic data**: P1, L, CCP-13. Build the scorers for all five benchmark sets now and add real data when access is approved.
- **T0.3 Documentation cleanup**: P2, S, NEW. Commit or discard the pending doc edits. Move stale root reports to `docs/archive/`. Keep one current status page.

#### Phase 1: Make answers trustworthy (P0 correctness)

- **T1.1 Separate the text pointer from full publication and keep old commits searchable**: P0, L, CCP-01. Shards and database facts are retained and expired together. *Done when new text is searchable while an analyzer is paused, and the commit before the latest two pushes still resolves.*
- **T1.2 Extract query services from the tool layer**: P0, M, NEW. Do this before T1.3, CCP-05 and CCP-09. Move SQL out of `CodeContextTools` into `SymbolQueries`, `GraphQueries` and `SearchQueries`. Split `IndexingService` into stage classes. Behaviour stays the same and existing tests stay green.
- **T1.3 One response format for every tool**: P0, M, CCP-03. Every answer reports coverage, truncation, the resolved revision and provenance. "No matches" is distinguished from "not indexed". Canonical `search` accepts multiple repos, and `read` returns a bounded default window.
- **T1.4 Performance guardrails**: P0, S, NEW. Configure the connection pool, per-statement timeouts and per-tool deadlines, set the Zoekt budget to match the 300 ms target, and add a trigram index for symbol search.
- **T1.5 Coalesce duplicate indexing jobs**: P1, M, CCP-04. Jobs are keyed by repo, commit and build intent, and one repo cannot occupy every worker.
- **T1.6 Legacy tool deprecation**: P1, S, NEW. Route the five legacy tools through the canonical code paths and announce a removal date.

#### Phase 2: Facts layer (L2, L3, data model)

- **T2.1 One symbol and evidence format**: P1, M, CCP-05. Exact SCIP, semantic and parser evidence share typed roles, kind, signature and range. Add a path+line → enclosing method lookup for RCA.
- **T2.2 Certified compiler inputs and build matrix**: P1, L, CCP-06. Record SCIP as ingested only after fenced publication, produce SCIP from builds that have dependencies, and add Gradle only if the pilot needs it.
- **T2.3 Reuse guarantees and versioned rebuilds**: P1, L, CCP-07. Add a generation manifest, re-index in the background when an indexer version changes, and prove warm and cold builds produce the same facts.
- **T2.4 PR overlays and symbol-level change classification**: P1, M, CCP-02.
- **T2.5 REST and Kafka evidence for the pilot frameworks**: P1, L, CCP-08.

#### Phase 3: Agent-facing compositions (L4, L6, L7, impact)

- **T3.1 Bounded, authorized mixed-graph impact and neighbors**: P0, L, CCP-09. Add `direction` and `hops` (default 1), walk call, library, REST and Kafka links, check access at every hop, and return deterministic ordered paths.
- **T3.2 Runtime edge reconciliation and RCA**: P1, L, CCP-10. Classify each edge as static+observed, traffic-only, or static-only for 30 days. Select the last good deploy and separate upstream from downstream.
- **T3.3 History and review metadata**: P1, M, CCP-11. Add symbol history, ownership precedence, and approved PR, issue and incident text.
- **T3.4 Rules catalogue and applicable-rule lookup**: P1, M, CCP-12. Track per-rule precision and a retire workflow, and include the rules in `pr_context`.

#### Phase 4: Platform hardening

- **T4.1 Trust boundaries and isolated analyzer runner**: P0, L, CCP-17. Use a separate least-privilege runner image for kotlinc, scip-java and Maven.
- **T4.2 Supply-chain CI**: P0, M, NEW. Add SAST (CodeQL), dependency scanning, secret scanning, image scanning, a CycloneDX SBOM, cosign signing, digest-pinned base images, a JRE runtime, a coverage gate and a release workflow that publishes the image.
- **T4.3 Kubernetes packaging**: P0, M, CCP-20 plus NEW. Define the `scip-inbox` claim and wire the producer. Add Kustomize overlays for dev, staging and prod, pod disruption budgets, resource limits, a preflight Job and a rollback runbook.
- **T4.4 Availability topology decision**: P1, M, NEW. Decide whether to run PostgreSQL with high availability (a managed service or an operator), whether the app can run two or more replicas (leases already exist), and how to replicate Zoekt shards. Record the decision with the pilot SLOs.
- **T4.5 Upgrades, retention and whole-environment recovery**: P0, L, CCP-14.
- **T4.6 Metrics and alerts**: P1, M, CCP-15. Measure push-to-first-correct-search, per-tool outcome class and latency, coverage gauges and dependency health, with tested alert delivery.
- **T4.7 Real GitHub ingress and identity**: P1, M, CCP-18.
- **T4.8 Schema Registry and OpenTelemetry adapters**: P1, M, CCP-19.
- **T4.9 Fault, overload and cleanup drills**: P1, M, CCP-22.
- **T4.10 Index fitness review**: P2, S, NEW. Run EXPLAIN on every tool query at pilot scale. Partition the vector index or use filtered search for generation and team scope.

#### Phase 5: Certify and roll out

- **T5.1 Representative load certification**: P1, M, CCP-16. Targets: push-to-search p95 under 60 s, successful tool calls p95 under 300 ms.
- **T5.2 Embedding expansion decision from benchmark results**: P2, M, CCP-23.
- **T5.3 Release acceptance on the exact candidate image**: P0, S, CCP-24.
- **T5.4 Per-agent rollout**: P1, M, CCP-21. Each agent goes through shadow, early adopters, A/B and general availability. The review agent needs at least 70% precision.
- **T5.5 Language coverage roadmap beyond Java**: P2, S, NEW. Decide whether Tree-sitter fallback is enough for other languages or whether each needs a SCIP indexer.

### Critical path

T0.1 → T1.1 → T1.2 → T1.3 → T2.1 → T3.1 → T4.3 → T4.5 → T5.1 → T5.3. T4.1, T4.2 and the benchmark (T0.2) can run in parallel from day one. T1.4 is a quick change that improves every latency number measured afterwards.

Three things need decisions from owners rather than engineering: the T0.1 scope record, the data-access policy for PR, issue and incident text (T3.3), and the availability topology (T4.4). Until T0.1 is signed, the SLO and pilot tasks have no targets to measure against.

---

## 2. Status of the scip-java integration

> **Question:** What is the status of the scip-java integration?

**scip-java works end to end on fixtures but is not production-ready.** The platform side, which validates, stores and serves the indexes, is solid and tested in CI. The side that *produces* indexes for real repositories is still a fixture-grade script, and it is not wired into the deployment. In the coverage matrix, compiler-exact Java definitions and occurrences (HLD-09) are **complete and verified**. Automatic production of exact indexes from real builds (HLD-10) is **partial**.

### What works

The pipeline is: push or PR, then a durable request, then the producer writes to an inbox, then the app ingests, then MCP serves the results.

- **Requests.** `ScipGenerationCoordinator` creates one idempotent request per repo and commit in `scip_generation_requests` (migration V26). It writes a request descriptor to an outbox folder for an external CI producer.
- **Running scip-java.** `scripts/ci/run-isolated-scip-java.sh` runs scip-java 0.14.2 as a javac plugin inside a hardened container. The jars and the Temurin image are checksum- and digest-pinned, and the container has no network, a read-only filesystem and file-size limits.
- **Ingestion is strict.** `ScipArtifact` checks the manifest's commit, tool version and SHA-256. It also checks that every document's blob hash and content match Git at that commit, that ranges fall inside the source, and that size limits hold. Anything else is rejected.
- **Storage.** Accepted indexes go into `semantic_symbols`, `symbol_occurrences` and `semantic_symbol_relationships` (V24). Symbols local to a file get a file-scoped ID.
- **Late arrival.** An index that lands after its commit was indexed triggers a re-index of both the default-branch and PR/snapshot generations. A rotated index for the same commit triggers it again.
- **Serving.** MCP `symbol` and `neighbors` return a `precise` block with status `AVAILABLE_FOR_INDEXED_DOCUMENTS`. When no index exists for the commit, they report `SCIP_UNAVAILABLE` and the parser-based graph covers the gap. `GET /api/index-jobs/scip/{owner}/{name}/{commit}` shows request state.
- **Evidence.** Hosted CI at `0993498` passed the producer end-to-end gate (`verify-scip-producer-e2e.sh`) along with the shared-library integration test (`SharedLibraryImpactPostgresIT`) and tests for occurrence classification and rotation.

### What's missing for production

1. **The producer is a fixture script, not a build integration.**
   - `scip-outbox-producer.sh` compiles at most 64 files, taken only from `src/main/java`.
   - Dependencies are on the classpath only if someone sets `CCP_SCIP_DEPENDENCY_CLASSPATH` by hand.
   - The manifest hard-codes `moduleIdentity: "local-fixture"` and `dependencyFingerprint: "producer-local"`.

   Real multi-module Maven repos would fail to compile, or would produce indexes without dependency information. That undermines the HLD's package-and-version global symbol IDs, which the platform currently approximates with its own Maven coordinate matching (HLD-14, partial).
2. **No Maven or Gradle integration.** Nothing runs scip-java through the project's build, so classpath, generated sources, annotation processors and reactor modules are not handled. Gradle is not supported at all.
3. **"Ingested" is recorded too early.** `markIngested` runs before the transaction that publishes the generation (`IndexingService` line 321, against line 332 onwards). If publication then fails, the request says `INGESTED` but no visible generation carries that index.
4. **Requests for a missing index retry forever.** A request with no index stays `REQUESTED` and is re-sent every 5 minutes at most, with no cap. It only becomes `FAILED` after an exception. There is no timeout and no "producer unavailable" state.
5. **The `isolated-worker` mode does nothing.** It is accepted in config, but the code says fulfilment "remains operator-driven", so no in-platform producer exists.
6. **The deployment can't run it.** `deploy/k8s/app.yaml` mounts a `scip-inbox` volume claim that `storage.yaml` doesn't define, and the outbox is a pod-local temporary directory no producer can reach. The operator handover (section 8) leaves this wiring to the operator.
7. **All-or-nothing ingestion.** One mismatched document rejects the whole index, and a failed load is only logged as a warning. That is safe, but it is silent: there is no coverage metric for the share of repos with an exact graph (HLD-87).
8. **Kotlin has no SCIP.** The request descriptor marks it `UNSUPPORTED_RETAIN_COMPILER_ANALYSIS`, and Kotlin relies on the separate compiler analyzer.

### What closes it

This maps to backlog task **CCP-06** plus parts of CCP-05, CCP-15 and CCP-20:

- Build a real producer that runs scip-java through Maven, and Gradle if the pilot needs it, with its real classpath. It should emit true module identity and dependency fingerprints and run in the isolated runner image.
- Move `markIngested` inside the publication transaction, and add a bounded `PRODUCER_UNAVAILABLE` or timeout end state.
- Add the `scip-inbox` claim and a shared outbox to the Kubernetes package, and deploy the producer as a Job or CI hook.
- Publish an exact-graph coverage metric per repo and alert when indexes are rejected.
- Prove it on the pilot repos: a multi-module Maven library plus two consumers, with correct versioned cross-repo IDs.

---

## 3. How service-to-service discovery works today

> **Question:** How is service-to-service discovery happening in the current system?

**Services are discovered by matching names extracted from source code, not by tracking service identity.** When a repo is indexed, extractors scan its code and config for things it *provides* (exports) and things it *uses* (imports). A SQL join in `ConsumerContractIndexRefresher.refreshGeneration` then links any export in one repo to an import with the same key in another repo. Traffic data is stored separately and is only linked at service level.

Infrastructure discovery is a separate matter: the app finds PostgreSQL, Zoekt and Ollama through fixed URLs in environment variables, which resolve via Kubernetes DNS. There is no registry such as Consul or Eureka. The rest of this section covers dependency discovery between services.

### How a link is built

1. **Extraction at index time.** About fifteen extractors in `port/contract/extract` run per commit. All of them use regex or file parsing, not the compiler.
   - **REST** (`RestContractExtractor`): server routes come from Spring, JAX-RS and OpenAPI. Client calls come from patterns like `restTemplate.getForObject(...)`, `webClient.get().uri(...)` and `@FeignClient`, plus Python, Go, JS, .NET and Rust patterns. The key is `rest:<METHOD>:<normalised path>`.
   - **Kafka** (`KafkaContractExtractor`): producers come from `producer.send(...)` and `ProducerRecord`. Consumers come from `@KafkaListener(topics=…)` and SmallRye `mp.messaging.*.topic`. The key is `kafka:<topic>`, and an Avro, JSON or protobuf schema hash is attached when one is found.
   - **Maven libraries** (`MavenContractExtractor`, `MavenConsumerBridge`): the key is the group, artifact and version. This is the strongest link type, because the Java analyzer resolves consumer calls to exact library methods.
   - **Others:** gRPC/proto, config keys, feature flags, cache and Redis keyspaces, database tables, enums, and string/URI formats.
   - **Constants and placeholders** (`ContractValueResolver`): constants and properties are resolved. A value that still contains `${…}` is **dropped** rather than kept as an unresolved link.
2. **Linking at publish time.** `refreshGeneration` inserts rows into `contract_links` when:
   - the export and import are in different repos,
   - both repos are enabled and visible to the same team, and
   - the keys are equal. For REST, the path must be equal and the method must be equal or `*`.

   Each link stores the provider and consumer file, line, commit and version as evidence. Its confidence is the lower of the two sides.
3. **Ambiguity handling.** If one import matches providers in more than one repo, confidence is capped at 0.40 and the link is marked `AMBIGUOUS`. It returns to `RESOLVED` when only one provider remains.
4. **Keeping links fresh.** When a provider changes, consumers that import the changed keys get durable refresh jobs (up to 50 per change, 5 attempts each). Links to superseded generations are deleted.
5. **Querying.** `CrossRepoImpactResolver` (used by `impact`, `impact_analysis` and `pr_context`) reads these links and follows library re-exports to find affected consumers.

### Runtime traffic

- `RuntimeTelemetryIngester` reads the OpenTelemetry service-graph metric `traces_service_graph_request_total` from Prometheus. Each series must carry `client_deployment_id` and `server_deployment_id` labels pointing at deployments registered through `DeploymentController`.
- It writes `runtime_observations` rows that are **always `kind='SERVICE'` with an empty destination**. These record which deployment talked to which, with event counts per time window.
- `incident_context` returns these observations. It only attaches static REST route candidates when an observation's kind is `HTTP_ROUTE`.

### Gaps against the HLD

- **REST links ignore the target service.** The HLD matches on "method plus normalised path, **and target service**", using base URLs resolved from config per environment. Here the key is only method and path, and placeholder URLs are dropped. So `GET /health` in service A links to every client calling `GET /health`, and common paths become ambiguous or wrong.
- **Telemetry never confirms a static link.** The automated ingester only writes `SERVICE` rows, but the route matching needs `HTTP_ROUTE`. Only manually inserted observations, as in the integration test, produce route candidates. Nothing yet labels edges as static+observed, traffic-only, or static-only for 30 days.
- **Kafka topics are matched by name only.** There is no mapping of topic names per environment, and no check that the class a consumer deserialises into is compatible with what the producer sends.
- **No call-site precision for REST or Kafka.** These links point to a file and line, not to the calling method, so impact cannot walk from an endpoint to the code that calls it.
- **Extraction is regex-based.** URLs built at runtime, wrapper clients and non-standard variable names (anything other than `restTemplate`, `webClient`, `client` and similar) are missed without any signal.

In the plan these are tasks **CCP-08** (REST and Kafka evidence with target-service resolution), **CCP-10** (matching traffic to edges) and **CCP-09** (a mixed graph walk across these links).

---

## 4. Recommended design for HTTP links between services

> **Question:** What do you suggest for having HTTP code links like "Service A is calling Service B", from both telemetry and code? This is a very important part of the system.

Build HTTP links from **three independent sources joined on one edge key**, rather than trying to make code extraction perfect:

- **Telemetry** tells you which calls actually happen.
- **Code** tells you where each call is made and what would break.
- **Config and deploy manifests** turn a URL or hostname into a service name.

Each source covers the others' blind spots. The platform keeps an edge for each combination of environment, caller service, callee service, HTTP method and route template. Each edge records which sources saw it, as the HLD requires.

### 4.1 Service identity registry

Without a registry nothing else joins, because each source names the same service differently:

- `spring.application.name`
- the Kubernetes Service name and its DNS name (`ledger.payments.svc.cluster.local`)
- ingress hostnames
- the Feign client name
- the OTel `service.name`
- the service name in deploy events
- the repo and module

Proposed tables:

- `services(id, name, repository_id, module_path, owner_team)`
- `service_aliases(service_id, alias_type, alias, environment, source, confidence)`

Populate them from three places:

- **Onboarding.** An optional `.codecontext.yaml` declares the services a repo contains.
- **Indexing.** Read `spring.application.name`, Helm values, Kubernetes manifests in the repo, and server context paths.
- **Runtime.** Use `DeploymentController` events and the `service.name` values seen in telemetry.

Show unmatched aliases to the owning team instead of guessing. This is the HLD's "flag low-confidence links for the owning team".

### 4.2 Telemetry: observed edges

This source delivers value first, because it is correct for active traffic no matter how the code is written.

**OTel Collector setup**

- Enable the `servicegraph` connector with `dimensions: [http.request.method, http.route]`. It pairs each client span with its server span and emits `client`, `server`, `server_http_route` and `http_request_method` labels. `http.route` is a template such as `/entries/{id}`, so label cardinality stays bounded.
- Turn on `virtual_node_peer_attributes` (`server.address`, `peer.service`) so calls to uninstrumented services still show up, as virtual nodes.
- Run the connector **before tail sampling**, on a gateway collector tier that routes spans by trace ID, so both halves of each call reach the same collector.
- Set resource attributes in every service at build and deploy time: `service.name`, `deployment.environment`, and `service.version` = the commit SHA. That gives a clean join to the `deployments` table without the custom `client_deployment_id` labels the ingester requires today.

**Platform changes**

- In `RuntimeTelemetryIngester`, write `kind='HTTP_ROUTE'` with method and route, instead of always writing `SERVICE` with an empty destination.
- Store `first_seen`, `last_seen`, request rate, and a few exemplar trace IDs as evidence.
- Record **telemetry coverage** per service and environment, meaning whether the service was instrumented in that window. Without it, "no traffic" can't be told apart from "not measured".

### 4.3 Code: static edges

**Provider side (callee).**

- Take routes from Spring and JAX-RS annotations, and prefer the springdoc OpenAPI spec generated per commit when it exists.
- Add the class-level prefix and `server.servlet.context-path`.
- Key the result to the owning service: `rest:<service>:<METHOD>:<route>`.

**Consumer side (caller).** This is the hard part. The fixes, in order of value:

1. **Detect clients by resolved type, not variable name.** The repo already runs JavaParser's symbol solver (`JavaSemanticCallSiteAnalyzer`). Match calls whose resolved target is `RestTemplate#exchange/getForObject…`, `WebClient.RequestHeadersUriSpec#uri`, `RestClient`, Feign interfaces, OkHttp, Apache HttpClient or Retrofit. The current regex only catches variables named `restTemplate`, `webClient` or `client`.
2. **Resolve the target service.**
   - Feign: `@FeignClient(name="ledger-service")` gives the service directly. A `url="${ledger.url}"` value is resolved through config.
   - RestTemplate, WebClient and RestClient: trace the base URL from `.baseUrl(...)`, `@Value("${…}")` fields, `@ConfigurationProperties` or constants into config keys. Resolve each key per environment from `application-{env}.yml`, ConfigMaps or Helm values. Map the host to a service through the alias table.
   - Stop dropping `${…}` placeholders, which `ContractValueResolver` does today. Keep each one as an unresolved key that can be resolved per environment later.
3. **Build path templates from code.** Within the calling method, constant-fold expressions like `base + "/entries/" + id` into `/entries/{}`. Also handle `UriComponentsBuilder` and `uri("/entries/{id}", id)`.
4. **Wrapper registry.** Most companies wrap HTTP calls in an internal SDK. Add a small config such as "`AcmeHttp#get(String path)` sends GET to argument 0, targeting the service named by `@AcmeClient`" so these calls are recognised without code changes.
5. **Record the calling method's symbol ID.** Then impact can walk from an endpoint to the caller's code and onward through that repo's call graph.

If no target can be resolved, emit an **inferred** edge. Its candidates are the providers matching method and route, ranked, and it is never shown as a fact.

### 4.4 Normalisation

Both sides must produce identical keys:

- Uppercase the method and strip trailing slashes.
- Convert `{id}`, `:id`, `<id>`, `*` and numeric or UUID segments to `{}`.
- Apply the context path and gateway prefixes.

Treat API gateway and ingress routing (Spring Cloud Gateway, Kong, nginx ingress rules) as one more source. For example, `/api/ledger/** → ledger-service` with the prefix stripped, so a call through the gateway resolves to the real callee.

### 4.5 Reconciliation: matching the sources

Every source writes evidence rows into one `http_edge_evidence` table. A reconciler builds `service_edges` keyed by environment, caller, callee, method and route, and assigns one state per edge:

| State | Meaning | Action |
|---|---|---|
| CONFIRMED | Found in code and seen in traffic | Highest confidence |
| OBSERVED_ONLY | Seen in traffic, no static match | Extractor gap: search Zoekt for the route literal to suggest a call site, and add it as an extractor test case |
| STATIC_ONLY_ACTIVE_UNKNOWN | Found in code, caller not instrumented | Show as derived, never as dead |
| PROBABLY_DEAD | Found in code, 30 days of telemetry on both sides, zero traffic | Flag for the owners |
| INFERRED | Code match on method and route only, target unresolved | Show as a possibility |

Confidence then combines the sources:

- **Static:** exact for Feign names or resolved config; derived when it goes through an environment config; inferred otherwise.
- **Observed:** volume and recency of traffic.

### 4.6 How it surfaces to agents

- **`neighbors` and `impact`.** Change an endpoint and the result lists the consumer services, with each call site's file, line and method at the consumer's deployed or branch commit. Each edge carries its state and evidence.
- **`contract_diff` plus impact.** A removed route or changed field flags the CONFIRMED consumers first.
- **`incident_context`.** Upstream and downstream services are listed per route with live rates, and OBSERVED_ONLY edges appear explicitly.
- **Metric.** Track the share of static edges confirmed by traffic, which is an HLD platform metric. Track OBSERVED_ONLY edges as an estimate of static-extraction recall.

### 4.7 Rollout order

1. **Telemetry first** (about 2 weeks). Build the service registry from deploy events and `service.name`, configure the collector, and ingest route-level observations. This gives a correct map of active edges for every instrumented service on day one.
2. **Provider keys with service identity** (about 1 week). Re-key REST exports and backfill existing contracts.
3. **Consumer resolution** (3–4 weeks). Add type-based client detection, Feign, base URL resolution through config, path folding and the wrapper registry.
4. **Reconciliation, states and metrics** (about 2 weeks). Feed OBSERVED_ONLY edges back into the extractor tests.
5. **Gateways, mesh and dynamic URLs**, as the pilot shows they are needed.

Measure on the pilot repos, using traffic as ground truth for active edges. The HLD cites static-only extraction reaching 93% precision and 85% recall on Java apps, so OBSERVED_ONLY should fall to a small residual.

### 4.8 Pitfalls

- Raw `url.path` in metric labels explodes cardinality, so use templates only.
- Sampling before the service-graph connector breaks the pairing of client and server spans.
- Low-frequency batch callers need a longer window before being marked PROBABLY_DEAD.
- Environments differ, so every edge must be scoped to one environment.

This design would replace the REST portion of backlog task CCP-08 and most of CCP-10.
