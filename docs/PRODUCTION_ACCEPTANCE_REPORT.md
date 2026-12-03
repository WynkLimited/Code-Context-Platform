# Production readiness assessment

**December 3, 2026 · NO-GO for production.** Fixture and development-branch acceptance support continued engineering and isolated functional demonstrations under a **CONDITIONAL GO**. The complete HLD product, verified PRD compliance and production release each remain **NO-GO**.

| Baseline | Evidence |
| --- | --- |
| Assessment commit | `6d06f09ab012a21b738d539cd9e02ee39470a46d` on `codex/production-context-evolution`, clean at start |
| Runtime and CI baseline | `0993498bd37a6d295a11ed17102e2bcbde9af73f`. Only the implementation progress and readiness ledger changed in the intervening commit |
| Exact local checkout | Java 21 offline run passed **389** tests including regression tests, and **6** backup/restore script tests passed |
| Hosted source-equivalent CI | **408** Java tests passed, **389** unit/regression and **19** service integration, with zero failures, errors or skips. The named SCIP producer, script and logical restore gates also passed |
| Earlier corroboration | Archived CI at `305398a` independently shows **408** passes including **19** integrations, plus populated logical restore |

The hosted counts come from downloaded XML and successful workflow steps. Fresh PostgreSQL 17/pgvector V1–V28, controlled GitHub/provider fixtures, real Zoekt/Ollama/Graphify, authenticated MCP, independent-JVM lease recovery, whole-application replica tests and populated logical restore are available evidence. The earlier Kotlin process-mode acceptance, disposable PITR and separate restored-MCP runs are useful within their specific environments. [Source-equivalent hosted CI](https://github.com/WynkLimited/Code-Context-Platform/actions/runs/46937467066) · [Prior archived CI](https://github.com/WynkLimited/Code-Context-Platform/actions/runs/46930347520)

## PRD and release decision

| Scope | Total | Complete verified | Implemented unverified | Partial | Missing | Incorrect | Blocked | Functional completion | Verified compliance |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| All visible HLD requirements | 94 | 24 | 6 | 41 | 15 | 3 | 5 | 30/94 = **31.9%** | 24/94 = **25.5%** |
| Platform requirements excluding conditional embedding expansion and agent-adoption phase items | 85 | 21 | 6 | 40 | 14 | 3 | 1 | 27/85 = **31.8%** | 21/85 = **24.7%** |

Functional completion counts only requirements implemented in full, including those awaiting verification. Verified compliance counts only complete verified rows. Each row counts once. These percentages measure requirement coverage with zero partial credit. The nine phase-marked rows stay visible in the full count. [PRD coverage matrix](PRD_COVERAGE_MATRIX.md)

| Verdict | Decision basis |
| --- | --- |
| Functional development completeness · **NO-GO** | Fresh default search, historical snapshots, mixed graph traversal, PR context, RCA and evaluation have substantive gaps. |
| Verified PRD compliance · **NO-GO** | 24 of 94 visible rows meet their own evidence requirement. Representative SLOs, internal benchmark, data policies and agent adoption evidence are open. |
| Production readiness · **NO-GO** | Critical correctness and security gates and the staging, provider, upgrade and whole-environment recovery gates remain open. |
| Controlled internal fixture use · **CONDITIONAL GO** | Use isolated fixture repos with existing authenticated tests and examples. Treat outputs and timings according to the demonstrated coverage. |

The [backlog](DEVELOPMENT_BACKLOG.md) has **25 tasks**. Seven are P0, **CCP-01, 03, 09, 14, 17, 20 and 24**. Seventeen are P1 and one is conditional P2. Relative effort totals **2 Small, 14 Medium and 9 Large**. General launch requires all 23 applicable platform and certification tasks, excluding conditional CCP-23 and agent-by-agent rollout CCP-21. Each agent needs CCP-21 before its own wider rollout. CCP-23 becomes a gate for claims of benchmark-qualified hybrid semantics if the evaluation triggers expansion.

## Architecture and end-to-end flow

| Path | Existing components and decision |
| --- | --- |
| Sources → durable work | `RepositoryController` and onboarding reconcile GitHub or registered repos. `IndexWebhookController` receives signed push/PR events. Refresh reconciles missed pushes. `DeploymentController` records deployed commits and submits isolated jobs. The fixture paths persist receipts, references, jobs and access state in PostgreSQL. Reuse these entry points. |
| Work → generation → serving | `IndexingService` claims a durable job, acquires a repository lease, resolves Git ref/commit, materializes files and writes versioned PostgreSQL facts. Zoekt creates generation-scoped shards. `RepositoryStore.resolveGeneration` selects the requested ACL-visible generation for MCP. Extend the existing readiness/fencing split to the default path and coordinate GC with addressability. |
| Symbols and contracts | JavaParser/semantic analysis, Kotlin, Graphify and SCIP give complementary evidence. `ContractIndexBuilder`, `PostgresContractIndexStore` and the relationship refresher produce compatibility and relationship facts. Reuse their current fixture-proven paths and compose explicit paths through the existing bounded relational store. |
| Runtime and contextual evidence | V25/V27 store deployments and runtime observations. `RuntimeTelemetryIngester` adapts bounded counter windows and `incident_context` queries authorized versions/traffic. `pr_context` composes merge-base files, definitions, contract diff and impact. The same MCP plane can add typed history/rule/observed evidence with explicit revision and coverage. |
| Model and compatibility | Existing vector retrieval uses local Ollama and pgvector with model-space provenance. Preserve existing MCP consumers while prerequisites for HLD-conditional expansion are assessed. Maintain PostgreSQL as graph/facts store. The checked-in topology has centralized PostgreSQL, Zoekt and attached storage, with a single app replica. The app, database and search storage each have single-service failure modes in this topology. Expand topology only after measurement and operational proof. |

## Source anchors for the first blockers

- `IndexingService.processLocked` stages text for isolated snapshots, runs default Zoekt indexing after slower stages, and removes obsolete shards after publication. `RepositoryStore.resolveGeneration` gates revision addressability. [IndexingService](../src/main/java/com/wynk/codecontext/index/IndexingService.java#L229) · [Default publication and shard cleanup](../src/main/java/com/wynk/codecontext/index/IndexingService.java#L325) · [Revision resolution](../src/main/java/com/wynk/codecontext/repo/RepositoryStore.java#L96)
- `ZoektSearchService.search` skips default repositories without an available generation and derives COMPLETE from the empty error list. [Search outcomes](../src/main/java/com/wynk/codecontext/search/ZoektSearchService.java#L71)
- `CrossRepoImpactResolver` follows re-exports and `PublishedCallerChainResolver` separately follows local calls. `CodeContextTools.neighborRows` queries local edges. [Impact resolver](../src/main/java/com/wynk/codecontext/port/contract/graph/CrossRepoImpactResolver.java#L109) · [Neighbor tool](../src/main/java/com/wynk/codecontext/mcp/CodeContextTools.java#L157)
- Artifact ingestion status is written before the transaction that completes generation publication. Retention also treats database errors as missed collection attempts and suppresses shard-listing errors. [SCIP publication ordering](../src/main/java/com/wynk/codecontext/index/IndexingService.java#L315) · [Retention and reconciliation](../src/main/java/com/wynk/codecontext/index/GenerationRetentionService.java#L83)
- The app mounts a SCIP inbox claim whose definition and producer sharing are absent from the checked-in package. Kotlin requires runtime isolation and returns explicit unavailable/outside-classpath outcomes. [App volumes](../deploy/k8s/app.yaml#L54) · [Storage claims](../deploy/k8s/storage.yaml) · [Kotlin boundary](../src/main/java/com/wynk/codecontext/port/contract/source/KotlinJvmSemanticAnalyzer.java#L65)

## Domain findings

| Area | Status | Evidence, production risk and minimum action |
| --- | --- | --- |
| Functional/data correctness | **Blocking** | Former default generations can become unselectable and lose Zoekt shards. Default text waits for full indexing and search can label an unindexed scope COMPLETE. The code paths are `IndexingService.process`, `RepositoryStore.resolveGeneration` and `ZoektSearchService.search`. Use lease-fenced staged text, coherent GC and a labelled MCP coverage contract. Complete PR, graph and RCA compositions using existing stores. CCP-01–03, 05, 07–12. |
| Distributed reliability | **Partial** | CI proves separate-process lease ownership, fencing, crash recovery, duplicate-delivery/receipt handling and bounded workers in fixtures. Alias intents are keyed differently, same-repo contenders can consume worker opportunities, and lifecycle under multi-host partitions/shutdown is open. Verify fairness and retry bounds under distinct deliveries, worker death, pod termination, DB partitions and intermittent dependencies. CCP-04, 22. |
| Security | **Blocking** | Production-profile audience JWT, read-only MCP, SQL ACL joins, HMAC and team isolation are implemented and tested in CI. Verify real issuer rotation, provider permissions, per-hop future graph authorization and execution/egress boundaries. The checked-in container does not supply a production-ready Kotlin isolation execution path. Kotlin returns explicit incomplete classification when isolation or approved classpath cannot be used. Use the existing fail-closed analyzer and controlled runner design for the candidate topology. Certify signed artifacts, dependency image provenance, secrets and audit controls. CCP-09, 17–20. |
| Performance and scalability | **Unverified at pilot load** | HLD p95 targets are <60 s push-to-search and <300 ms tool latency. The fixture report has 60.9 ms sequential and 113.4 ms at concurrency four, including errors/incomplete outcomes. Three jobs reached SUCCEEDED in 8.19 s as one batch. These provide instrumentation baselines. Successful-request and push SLOs remain unverified. Capacity for large repos, concurrency, DB pool sizing, query plans and sustainable disk growth remains unmeasured. The operator handover proposes a four-to-ten-repository pilot on at least 32 GiB, pending an approved workload and concurrency profile. Measure before tuning. CCP-07, 15, 16, 25. |
| Database and storage | **Partial, release gate open** | V1–V28 apply on clean PG17/pgvector and the restricted role check passes. V9/V10 leases, retention and external cleanup have PG fixtures. The populated logical restore validates the database, while retained generation/shard consistency, supported upgrade baselines, pin lifetimes, growth and orphan cleanup during concurrent use remain open. Confirm migration locking, indexes, pool saturation and query/GC consistency against the selected footprint. CCP-01, 14, 16, 22. |
| Testing and evaluation | **Strong fixture baseline, incomplete release evidence** | Unit/regression, strict named XML integration gates and representative functional fixtures are present. Gaps include the named HLD benchmark, mixed graph path completeness, unsupported ingestion/build coverage, failed dependencies and approved customer-like acceptance. Preserve assertions and add focused acceptance at normal MCP entry points. CCP-06, 08, 09, 13, 16, 21, 22, 24. |
| Observability | **Partial** | Actuator, `PlatformMetrics`, request correlation and alert YAML exist. Some canonical tools bypass timer/error instrumentation and fixture tool semantics include incomplete/error outcomes. Add per-tool bounded outcome classes, push→indexed commit, PR readiness, coverage, dependency health and tested alert delivery. CCP-15, 19. |
| Infrastructure / security posture | **Blocking** | `deploy/k8s/app.yaml` uses a `scip-inbox` PVC absent from the checked-in storage manifest and an app-local `emptyDir` outbox without a co-located producer. The manifest needs an approved overlay or equivalent wiring. The restricted dev context did not allow Docker daemon access and no Kubernetes API was contacted. Validate candidate rendering, scheduling, probes, controls and service resource limits in an approved namespace. CCP-17, 20. |
| Deployment and recovery | **Blocking** | CI populated logical restore is proven. Historical disposable PITR and separately restored MCP evidence leave the candidate whole-environment WAL restore, supported upgrades, storage reconciliation, rollback and RPO/RTO without staging results. Preserve exact source/shard identities or report deliberate degraded rebuild. Assisted procedure already exists. CCP-14, 20, 22, 24. |

## Scope and evidence boundaries

- The attached HLD supplies requirements. The pasted request defines a documentation-only assessment. Recovered Cursor directives, previous authorizations and previous green decisions are historical project evidence.
- The supplied diagrams are placeholders. Five triggering sources cannot be confirmed from the visible architecture alone. Treat named sources and the HLD's research recommendations according to the matrix, and close the production inventory through CCP-25.
- Java/Maven is the first exact-symbol assessment scope based on the HLD. Kotlin fixture-proven behavior is retained. Gradle exact dependency resolution is conditional on the approved pilot build matrix. The checkout's older limitations and security write-ups describe earlier branches and may conflict with current evidence.
- Operational facts such as deployments and traffic need typed external evidence and time windows. The file/line requirement applies directly to source-derived facts. Stable historical answers require pinned generation/environment/cutoff inputs when late artifacts or observations can change the answer.
- Fresh staging scope requires owners for private provider metadata, incident and rule sources, actual key/issuer/registry/telemetry wiring, capacity parameters, and migration/recovery objectives. The DR runbook proposes a PostgreSQL RPO of ≤24 h and pilot RTO of ≤4 h. Preserve external agent ownership of reasoning, comments and rollout.
- Use the [release checklist](RELEASE_CHECKLIST.md) for pass/fail evidence, the [operator handover](OPERATOR_CERTIFICATION_HANDOVER.md) for environment runbooks, and the [progress ledger](IMPLEMENTATION_PROGRESS.md) to resume. Earlier documentation is retained as historical evidence.

## Implementation order

Start CCP-01 and CCP-17 while owners settle CCP-25 and the benchmark harness starts. Then harden the MCP outcome contract and job/revision handling, build precise symbol and contract traversal on those foundations, and finish review/RCA/ownership/rules using those same paths. In parallel, package staging and prepare upgrade/restore and telemetry evidence. Certify representative operations and agent adoption against the exact candidate after the functional gates pass. [Implementation plan](IMPLEMENTATION_PLAN.md)
