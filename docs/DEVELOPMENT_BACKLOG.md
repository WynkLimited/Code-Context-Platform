# Development backlog

## Active CCP.md execution scope, December 7

The 33 attached task IDs below govern this iteration. The December 3 CCP-01–25 descriptions below them retain their historical evidence and acceptance criteria. The current verification record is in [implementation progress](IMPLEMENTATION_PROGRESS.md).

| Phase | Task | Confirmed outstanding criterion or carried evidence |
| --- | --- | --- |
| 0 | T0.1 | Externally blocked on signed pilot cohort, approvals and recovery objectives. |
| 0 | T0.2 | Externally blocked on approved historical labels and cohort. Synthetic scorers and precision denominators are verified. |
| 0 | T0.3 | Historical status reports now point to the active ledger. |
| 1 | T1.1 | Verified early text, pinned old revisions and core-only publication. Representative push-to-correct-search timing is tracked in T5.1. |
| 1 | T1.2 | Shared query components exist. SQL still lives in composite methods. Extract while fixing concrete composition defects. |
| 1 | T1.3 | Mixed-walk truncation and disabled embedding coverage propagate. Canonical payload and deadline consistency remain open across composite tools. |
| 1 | T1.4 | PostgreSQL and Zoekt budgets exist. A per-statement timeout alone does not cap a multi-statement walk. |
| 1 | T1.5 | Coalescing and lease fencing have hosted fixtures. Fairness under a hot repository still needs load evidence. |
| 1 | T1.6 | Legacy protocol compatibility has hosted coverage. Verify delegation and deprecation policy. |
| 2 | T2.1 | Preserve ranged SCIP, fallback and stack-line lookup. Verify role and signature consistency for all evidence types. |
| 2 | T2.2 | Classpath-free and dependency-bearing compilation verified locally. Certify the selected pilot builds and automatic producer wiring. |
| 2 | T2.3 | Generation manifests and refresh exist. Verify warm/cold equivalence across model and indexer changes. |
| 2 | T2.4 | Signed PR revisions and source change reporting exist. Thin overlay and clean-head equivalence remain distinct acceptance criteria. |
| 2 | T2.5 | Bind client calls to methods and configured environment-specific targets. Verify serializer and field-use evidence. |
| 3 | T3.1 | Revision-aware contract and runtime paths have disposable ACL evidence. Verify complete symbol-to-runtime composition and pinned historical links. |
| 3 | T3.2 | Attested good deployment and directional evidence have disposable verification. Validate field-level reconciliation, coverage and deployed stack/change composition. |
| 3 | T3.3 | Approved current-head projection enforces caller ACL and excludes stale metadata. Signed ingestion policies and private issue/incident connectors remain open. |
| 3 | T3.4 | Bounded path lookup, owner-scoped weekly precision, and retirement verified with PostgreSQL. Review-harness ingestion and historical evidence need approved inputs. |
| 4 | T4.1 | Compiler consumes immutable dependency bundles without running build lifecycles. Cluster-isolated Kotlin, dependency assembly and unattended external SCIP verification remain open. |
| 4 | T4.2 | Candidate scanner and CodeQL passed after dependency updates. Release still requires approved coverage floor, frozen candidate identity and signing evidence. |
| 4 | T4.3 | Overlay render and PVC references verified. Staging runner, writable volumes, preflight, rollback and certificate configuration remain open. |
| 4 | T4.4 | Replica fixture exists. HA, storage and shard topology require agreed SLOs and an operator decision. |
| 4 | T4.5 | Disposable logical restore and V34 least-privilege migrations passed. Verify the approved baseline inventory, WAL/PITR, whole-store identities and targets. |
| 4 | T4.6 | Signed receipt to TEXT, successful latency and rule firing verified locally. Representative coverage gauges and alert delivery remain open. |
| 4 | T4.7 | Reuse hosted controlled GitHub/identity fixtures. Live installation and issuer rotation need approved identities. |
| 4 | T4.8 | Method, deployment identity, counter and recovery guards have local evidence. Certified registry and Collector inputs require staging. |
| 4 | T4.9 | Dry-run modes cannot produce a successful execution claim. Run the authorized isolated outage, overload and recovery drills. |
| 4 | T4.10 | Inspect plans at agreed pilot cardinality. Dataset and workload are outstanding. |
| 5 | T5.1 | Workload-based per-tool reporting and warmup exclusion verified. Representative workload and signed-push-to-correct-search measurements are outstanding. |
| 5 | T5.2 | Expansion deferred pending measured gain on the approved benchmark. |
| 5 | T5.3 | Require exact candidate digest, acceptance artifacts and sign-off. |
| 5 | T5.4 | Pilot agents and reviewed shadow, adopter and A/B records require agent owners. |
| 5 | T5.5 | Java/Maven and fallback fixtures exist. Additional supported languages require pilot scope. |


Baseline `6d06f09ab012a21b738d539cd9e02ee39470a46d`, December 3, 2026. PRD IDs refer to the [coverage matrix](PRD_COVERAGE_MATRIX.md). Follow the [implementation plan](IMPLEMENTATION_PLAN.md) and record results in the [progress ledger](IMPLEMENTATION_PROGRESS.md). **Open** means engineering or validation can start when listed dependencies are ready. **External** means approved environment, evidence or ownership is needed. **Conditional** applies when the HLD condition is met. Effort is relative and excludes calendar wait.

The release-blocking flag applies to the full launch unless a narrower scope is named. P0 indicates critical correctness, security, data integrity or release gate risk. P1 covers required product functionality or operational evidence. P2 covers optional additions. Gate references point to the [release checklist](RELEASE_CHECKLIST.md). Use the Java 21 commands and disposable-service prerequisites in that checklist.

### CCP-01 — Publish default text independently and retain addressable revisions

**Architecture and correctness · P0 · Large · Open · Blocks fresh, pinned search.** HLD-08, 17, 26–28, 33, 66, 69, 73. Depends on CCP-25 for scope targets only.

- **Evidence and impact.** `IndexingService.process` stages early text only for isolated snapshots, indexes default text after embedding/analysis, then removes some retired shards. `RepositoryStore.resolveGeneration` excludes former default generations. A failed analyzer can hold back new text and an indexed SHA can lose reproducibility while its database facts survive.
- **Implement.** Reuse V23 readiness, lease fence, Git ref state, generation names and GC outbox. Separate text-ready default pointer from complete publication, retain eligible retired generations and shards together, and expose a generation/evidence selection where a SHA has multiple materializations. Recheck ref, configuration and job attempt at promotion and preserve legacy complete-publication semantics. Allow the required text and graph tiers to complete with a deliberately disabled embedding layer.
- **Verify.** In `SharedLibraryImpactPostgresIT` and `GenerationRetentionPostgresIT`, pause/fail an analyzer and fetch the new default text while complete tools stay explicitly on their old generation. Advance the branch twice and query the prior retained SHA end to end. Assert stale workers cannot promote, retention removes both facts and shard, and pre-GC reads and retries have explicit outcomes. G02/G03.

### CCP-02 — Finish PR overlays and source-level change classification

**Incomplete implementation · P1 · Medium · Open · Blocks review launch.** HLD-24, 60, 71. Depends on CCP-01 and the CCP-05 evidence contract.

- **Evidence and impact.** V23/V28 and `CodeContextTools.pr_context` track signed base/head/merge state and diff file blobs. They reuse a published baseline where possible and return definitions in changed files. This can surface unchanged definitions as the only symbol signal and makes review latency dependent on snapshot work.
- **Implement.** Record the selected immutable PR parent and compose changed/deleted facts using the generation model. Compute added, modified and removed symbol evidence against the merge base. Reuse signed ref, existing cursors, contract diff and impact composition.
- **Verify.** `SharedLibraryImpactPostgresIT` exercises two open PRs across rebase, rename and deletion. Materialized answers equal a clean head build, unchanged symbols/separate PRs remain isolated, ambiguous/missing bases are explicit, and close/merge publication behavior survives. G02/G04.

### CCP-03 — Make canonical MCP scope, evidence, bounds and failure states consistent

**Incorrect implementation · P0 · Medium · Open · Blocks safe agent consumption.** HLD-13, 47–48, 66–70. Depends on CCP-01 for final selection behavior.

- **Evidence and impact.** `ZoektSearchService.search` skips repos lacking a default generation and may return COMPLETE. `CodeContextTools` hard-caps several SQL results silently and default read can return an entire smaller file. Canonical search requires one repo while the legacy path fans out. Empty coverage can be mistaken for no matches.
- **Implement.** Reuse the existing MCP registration, source range helpers and exception handling. Add optional authorized repo scope with resolved revisions, explicit coverage/error/truncation and small byte/line windows. Carry uniform fact evidence and change-sensitive generation identifiers. Keep legacy names, arguments and payload contracts usable.
- **Verify.** `ZoektSearchServiceTest`, `McpToolConfigurationTest`, `CodeContextToolsIsolationTest` and SL assert mixed scopes, zero matches vs unavailable shards/revisions, timeouts, malformed/oversize/empty sources, stable ties, saturation and cursor behavior. Check all tool schemas with an HTTP client, including legacy callers. G02/G03.

### CCP-04 — Coalesce commit work and harden durable claims

**Architecture and correctness · P1 · Medium · Open · Blocks reliable indexing under replay.** HLD-30. Depends on CCP-01 publication semantics.

- **Evidence and impact.** `IndexWebhookController` dedupes event receipts. `IndexingService.enqueue*` also uses per-delivery keys or random snapshot keys. The bounded worker pool can then claim multiple same-repo jobs, leaving contenders to requeue. Crash/fence coverage exists, with live replay and backlog fairness still open.
- **Implement.** Use existing receipt, lease and durable work paths. Coalesce equivalent repo/config/commit/build-intent jobs while preserving explicit force-rebuild and artifact enrichment. Avoid consuming all workers with one repo. Align heartbeat, shutdown/requeue, attempt fencing and bounded retry with jitter where useful.
- **Verify.** In SL, `RepositoryRefreshPostgresIT` and `ApplicationReplicaConsistencyPostgresIT`, deliver identical and distinct IDs for the same commit, retry interrupted work, move a ref and issue a deliberate rebuild. Assert one equivalent publication, bounded competing work, unrelated repo progress and visible terminal failure. G02/G06.

### CCP-05 — Serve a unified symbol and precise evidence contract

**Incomplete implementation · P1 · Medium · Open · Blocks required graph/navigation fidelity.** HLD-12–15, 49, 60, 63, 67. Can run alongside CCP-01 on API design. Depends on CCP-03 for shared response conventions.

- **Evidence and impact.** `ScipArtifact` persists ranged occurrences and document-local identity. `CodeContextTools.symbolRows/scipEvidence` expose loosely coupled structural and precise outputs. Roles, signature and compiler-vs-fallback evidence are inconsistent and callers cannot reliably resolve a stack line to an enclosing method.
- **Implement.** Map exact SCIP, reconciled semantic and parser evidence into the shared response with typed roles, identity, kind/signature and range. Reuse `ScipJavaSymbol`, `ScipOccurrenceReconciler` and `SemanticArtifactOwnership`. Add a bounded path/line lookup for RCA and an exact ID path that preserves local identity scope.
- **Verify.** Extend `ScipJavaSymbolTest`, `ScipOccurrenceClassificationTest` and SL with known overloads, inheritance/override and implementation, import/reference, two local documents sharing the same local ID, generated/unsupported source, fallback and deployed line-to-method. Assert no double counts and correct file/line, roles and provenance through MCP. G04.

### CCP-06 — Certify compiler inputs and the supported dependency matrix

**Incomplete implementation · P1 · Large · Open · Blocks exact JVM claims for the selected pilot.** HLD-10, 14, 35, 87. Depends on CCP-17 for worker boundary, CCP-20 for staging wiring and CCP-25 for build scope.

- **Evidence and impact.** CI-099 exercises automated SCIP for classpath-free Java input. `MavenClasspathResolver` already supports Maven reactors and restricted HTTPS. `ContractIndexBuilder` labels Gradle coverage as missing. Without dependency evidence, source matches can be attributed to the wrong library revision or silently fall back. `markIngested` runs before final fenced publication, which can report an ingested artifact whose generation has never become visible.
- **Implement.** Reuse the digest-pinned producer, coordinator and Maven resolver. Bind dependency manifests/tool versions to exact artifacts and generation reuse. Associate completed SCIP status with a successful fenced generation and bound outstanding requests when a producer stays unavailable. Produce Java SCIP from dependency-bearing approved builds. Add Gradle only if selected pilot support requires it, using an approved isolated producer or build artifact, and keep an explicit coverage gap elsewhere.
- **Verify.** Run `bash scripts/ci/verify-scip-producer-e2e.sh` with its pinned Docker image and tools. Extend SL, `MavenRemoteModelIT` and GFI to cover dependency changes, overlapping class ownership, reactor Java/Kotlin, wrong inputs and failed builds. Require correct cross-version IDs, visible fallback and an exact/eligible repo denominator. Fail publication after artifact persistence and prove visible status and retry/reconciliation remain consistent. G04/G08.

### CCP-07 — Finish reuse guarantees and versioned rebuilds

**Architecture and correctness · P1 · Large · Open · Blocks the declared incremental and upgrade guarantees.** HLD-17–18, 23–24, 32. Depends on CCP-01 and CCP-02 for parent/readiness semantics.

- **Evidence and impact.** GFI, raw contract cache and SL prove Graphify AST, vector, some extractor and SCIP reuse. `IndexingService` carries several fingerprints and copies rows, but slow contract families still rebuild and no fleet-wide version refresh is evidenced. Partial invalidation risks stale facts and unnecessary work.
- **Implement.** Extend existing `PublishedFileDelta`, `GenerationContractExtractionCache`, model/dependency fingerprints and scheduled refresh. Add a minimal generation manifest and safe reuse by family. Schedule bounded rebuild on indexer epoch change and keep old answers addressable. Choose physical deduplication only if retention/benchmark evidence warrants it.
- **Verify.** SL, GFI and `ContractExtractionCachePostgresIT` compare warm/cold normalized facts for add/edit/delete/rename, config/dependency changes, branch/PR, tool version change, and crash/resume. Record analyzer work and unchanged inputs. Do not accept stale generation evidence after an epoch shift. G04/G06.

### CCP-08 — Complete REST and Kafka contract evidence for pilot frameworks

**Incomplete implementation · P1 · Large · Open · Blocks review impact on selected REST/events.** HLD-36–37, 46. Depends on CCP-25 for frameworks, environment aliases and schema formats. CCP-19 is provider certification.

- **Evidence and impact.** `RestContractExtractor`, `KafkaContractExtractor`, `ContractValueResolver`, compat engines and the refresher already pass selected ambiguity and Avro fixtures. Static consumers can lack target-service, serializer or field-use evidence.
- **Implement.** Expand configured method/path/service and topic/producer/listener schema matches for the approved fixtures. Reuse existing metadata, oasdiff, registry adapter and confidence rules. Record field-level evidence where resolvable and explicit contract-only candidates elsewhere.
- **Verify.** SL contains two REST providers with overlapping route and environment configs, two topics with same local alias, a schema evolution differing by producer/consumer and schema input failure. Assert removal, field changes, split spec, alias conflict/demotion and true vs unresolved consumers. G04/G08.

### CCP-09 — Compose the bounded, authorized impact and neighbors graph

**Architecture and correctness · P0 · Large · Open · Blocks trustworthy cross-repo impact.** HLD-39–42, 46, 50–51, 61, 66–69. Depends on CCP-03, CCP-05 and CCP-08. Contract/static portion can precede CCP-10.

- **Evidence and impact.** `PublishedCallerChainResolver` walks intra-repo calls independently. `CrossRepoImpactResolver` follows explicit re-exports. Canonical neighbors has no direction/hops and does not include runtime/contract edges. Missing paths can understate impact or overstate uncertain matches.
- **Implement.** Reuse relational stores, current resolver and scoped snapshots. Add symbol/contract roots, configurable direction, default one-hop and bounded mixed traversal with authorized endpoints at each step, deterministic paths, exact dependency versions and explicit completeness. Compose these results in `pr_context`.
- **Verify.** SL and resolver tests cover a three-repo mixed call/artifact/REST/Kafka chain, a cycle, pinned old/new consumers, a hidden intermediate, stale/unknown versions and bounded traversal. Assert ordered evidence on every link, reproducible output for fixed inputs and zero disclosure through hidden repos. G04/G07.

### CCP-10 — Reconcile runtime edges and finish deployed-revision RCA

**Missing and incomplete functionality · P1 · Large · Open · Blocks RCA launch and runtime confidence claims.** HLD-21–22, 38, 51, 63–65, 67, 69, 72, 88. Depends on CCP-05, CCP-08 and CCP-25 for deployment identity/known-good evidence. Integrates with CCP-09 and CCP-19.

- **Evidence and impact.** `DeploymentController`, `RuntimeTelemetryIngester` and `incident_context` report versioned service windows. Static route candidates match path independently, prior distinct deployment is not attested good, and telemetry coverage does not classify static/observed edges.
- **Implement.** Add an evidence-backed good-deploy selector and bounded commit/method changes, distinct upstream/downstream results with coverage, and stack frame lookup at each possible deployed version. Reconcile observations using available method/path, topic and environment identity. Keep service-level observations separate from unsupported attribution, and emit inactivity candidates only over adequate telemetry windows.
- **Verify.** SL plus `RuntimeTelemetryIngesterTest` and staging fixtures distinguish healthy/failed/rolling deployments, actual earlier good revision, three distinct services, team-denied endpoints, missing method identity, replay, reset/gap and static-only/observed-only/confirmed states. Assert correct rate, time windows and unavailable markers. G04/G08.

### CCP-11 — Serve approved history and review metadata

**Missing functionality · P1 · Medium · Open · Blocks full review and linked incident history.** HLD-54–57, 62, 71. Depends on CCP-25 data approval and CCP-05 for symbol identity.

- **Evidence and impact.** Git history/blame and committed CODEOWNERS are wired. V23 records signed PR state and SHAs without linked PR/issue/review/incident facts. Reviewers lack provenance for intent and ownership.
- **Implement.** Reuse `GitRepositoryManager`, `IndexWebhookController`, V23 and the provider client. Add path owner evaluation and symbol-to-file history. Project only approved PR/issue/review/incident fields with originating evidence, scoped access and retention. Compose in `history` and `pr_context`.
- **Verify.** Pinned source and provider fixtures cover path precedence, symbol rename/removal, private issue/incident denial, revisions and metadata redaction/deletion. Assert authorized MCP fields and explicit withheld/missing states. G04/G07.

### CCP-12 — Deliver applicable rules and a measured rule catalogue

**Missing functionality · P1 · Medium · Open · Blocks convention-aware writing and review.** HLD-58–59, 62, 70–71, 83. Depends on CCP-25 for policy and CCP-13 for precision inputs.

- **Evidence and impact.** Mirrors can read committed instruction files, but no serving path resolves applicable rules and no curated catalogue/precision record was found. Review context cannot justify rule applicability.
- **Implement.** Reuse Git exact reads and source evidence, add scoped rule lookup for changed inputs plus a curated catalogue with owner, version and precision evidence. Store approved adjudication summaries and present stale or insufficient samples. Use a thin MCP composition for review and writing.
- **Verify.** Golden nested instruction/override fixtures prove pinned revision, path precedence, authorization and rule version. Weekly report computes correct denominators from labeled samples and retire/disable behavior in the catalogue. G04/G05.

### CCP-13 — Establish the internal evaluation benchmark

**Testing and regression coverage · P1 · Large · Open · Blocks agent reliance and embedding decision.** HLD-59, 73, 77–85. Depends on CCP-25 for data access/cutoff. Begin synthetic runner and scorer before production data or other features arrive.

- **Evidence and impact.** SL fixtures and the classifier prove selected synthetic behaviors. The current performance probe includes errors and incomplete outcomes. Historical quality remains unmeasured.
- **Implement.** Keep evaluator external to live request execution. Version the corpus, labels, temporal split/cutoff, source policy, evaluator and output. Reuse MCP examples and gold fixture definitions. Add localization all-gold File Acc@5/Function Acc@10, impact precision/recall, RCA top-three hit, review SZZ+clean precision/recall/F1, and Q&A top-five scoring on 50–100 real questions.
- **Verify.** Gold scorer tests handle ties, multiple golds, clean negatives and unavailable responses. Publish per-set counts, pinned SHAs, results, coverage and owner-approved acceptance thresholds. Feed agent online metrics to CCP-21 and compare text/graph with optional embeddings. G05.

### CCP-14 — Certify upgrades, retention and whole-environment recovery

**Infrastructure and deployment · P0 · Large · Open with external staging sign-off · Blocks data integrity and recoverability.** HLD-33. Depends on CCP-01 retention behavior and CCP-20 staging storage.

- **Evidence and impact.** CI-099 exercises fresh V1–V28 and populated logical restore. Disposable PITR and earlier logical-restore MCP are documented. Candidate upgrades from supported releases and coordinated recovery across Git, Zoekt, Graphify, SCIP state and DB remain unproven.
- **Implement.** Reuse Flyway forward migrations and backup/PITR scripts. Define approved upgrade sources and RPO/RTO. The existing DR runbook proposes ≤24 h RPO and ≤4 h pilot RTO. Confirm these within the selected footprint. List durable inputs and reconstructible artifacts. Add a recovery procedure restricted to approved non-production environments. Bound storage growth and record protection/expiry for published, retained PR/deploy generations and hot operational records. Surface failed cleanup and artifact reconciliation distinctly from expected lock contention.
- **Verify.** Seed a fixture from each supported baseline, run candidate Flyway with the actual role, validate compatibility/constraints/query plans, restore to a known WAL point with before/after witnesses and start the app. Authenticated MCP reproduces pinned facts/shards and ACLs or reports degraded while rebuilding. Measure actual data loss and restoration time against approved objectives. G06/G09.

### CCP-15 — Measure coverage, freshness, latency and dependency health

**Observability and operations · P1 · Medium · Open · Blocks measurable SLO and incident response.** HLD-27, 86–88, 91. Depends on CCP-01 for text readiness signal and CCP-10 for edge registry semantics.

- **Evidence and impact.** `PlatformMetrics` wraps selected legacy/tools and exposes aggregate timers/counters. Canonical tools and tool-response error/incomplete states are inconsistently counted. Existing alerts have limited lag/dependency coverage.
- **Implement.** Instrument all MCP callbacks and all outcome classes, push-received to first searchable right SHA, PR readiness, queue/worker age, dependency failure and stuck cleanup. Add low-cardinality coverage counters and alert rules using existing Actuator/Prometheus and structured correlations.
- **Verify.** `PlatformMetricsTest`, `PrometheusAlertsConfigTest`, approved staging scrape and alert simulations demonstrate expected histograms and alert delivery for lag and outage. Zero secret/source/high-cardinality labels. Compare metric totals with fixture request logs. G08/G10.

### CCP-16 — Certify representative workload and HLD latency

**Performance and scalability · P1 · Medium · External · Blocks capacity certification.** HLD-27–28, 86, 90. Depends on CCP-01, CCP-03, CCP-15, CCP-20 and CCP-25.

- **Evidence and impact.** The latest probe reports fixture percentiles with 24/24 read/contract_diff/pr_context errors and many incomplete calls. The batch duration measures queue to job success, not signed-push text visibility. No population, sustained load or service capacity claim follows.
- **Implement.** Reuse and extend `scripts/mcp-tool-latency-probe.py` for valid tool inputs and both cold/warm representative cases. Exercise signed pushes/PRs, simultaneous indexing and successful interactive retrieval on the approved footprint. Measure CPU, memory, disk/IO, pool/queue behavior and explain slow SQL before tuning.
- **Verify.** Publish raw samples, result classes and response sizes independently of successes, fixture/scale metadata, per-tool successful p95 <300 ms, and push-to-first-correct-search p95 <60 s. PR target, error budget and footprint from CCP-25. Detect overload and recovery while preserving correctness. G10.

### CCP-17 — Close production trust boundaries

**Security and reliability hardening · P0 · Large · Open · Blocks source/credential and build isolation assurance.** HLD-42, 92. Can start independently. Complements CCP-09, CCP-18 and CCP-20.

- **Evidence and impact.** Team ACLs, audience JWT, input/path safeguards, rate limits and isolated Kotlin/SCIP support exist. `Dockerfile` does not ship the Kotlin isolation wrapper and the checked-in app has no configured launcher. Check analyzer, Maven, mirrors and provider trust against actual deployment. A disabled/downgraded worker boundary can suppress supported exact analysis and exposes shared resources.
- **Implement.** Reuse `ProductionConfigurationCheck`, process restrictions, output limits, outbound policies and existing isolated-runner scripts. Wire a least-privilege boundary for selected analyzers, ensure production setup fails visibly for required unavailable analyzers, and validate allowed egress, trust boundaries, secret handling and package provenance. Add approved image/SBOM and dependency checks.
- **Verify.** `ProductionConfigurationCheckTest`, `SubprocessHardeningTest`, `OutboundUrlGuardTest`, ACL regression and staging isolation/resource tests. Confirm required compiler succeeds under configured boundary and blocked capabilities stay denied with actionable diagnostics. Security owners sign residual risks. G07.

### CCP-18 — Certify real GitHub ingress and organization identity

**External dependencies and blockers · P1 · Medium · External · Blocks unattended trusted operation.** HLD-02, 05, 71, 92. Depends on CCP-20 and CCP-25 for provider/issuer. Parallel with CCP-19.

- **Evidence and impact.** `GitHubAppIntegration`, operation-specific credentials and signed ingress passed controlled fixtures. `McpAudience` loads static public keys. Actual IdP rotation rollout and installation permission drift remain unverified.
- **Implement.** Reuse the provider and JWT interfaces. Bind approved installation, webhook event inventory, issuer/audience, narrow admin scope and publish procedure for JWKS/key rotation and provider revocation.
- **Verify.** Execute the [operator handover](OPERATOR_CERTIFICATION_HANDOVER.md) in authorized non-prod. Save signed push, PR open/update/close, duplicate/stale and missed-delivery recovery evidence. Prove read-only code token permissions, wrong audience rejection, rotation grace/retirement and cross-replica revocation. G07/G08.

### CCP-19 — Certify Schema Registry and Prometheus/OTel adapters

**External dependencies and blockers · P1 · Medium · External · Blocks live Kafka and RCA observation claims.** HLD-37–38, 65, 72, 91. Depends on CCP-08, CCP-10, CCP-15 and CCP-20. Begin access approval immediately.

- **Evidence and impact.** `SchemaRegistryEvidence`, `RuntimeTelemetryIngester` and scripts have functional/unit/disposable probes. There is no archived org registry compatibility or downstream/upstream service-graph smoke for the candidate.
- **Implement.** Use the read-only allowed subjects and explicit deployment labels from the existing adapters and operator runbook. Preserve evidence identity, authorize both endpoints and make unavailable external evaluation visible.
- **Verify.** Capture known compatible/incompatible versions, denied/timeout behavior, replay-safe observation windows, reset, ambiguous labels and distinct deployment SHAs from the configured Collector→Prometheus→MCP route. Confirm metrics/alerts in approved staging. G08.

### CCP-20 — Complete Kubernetes staging packaging and service preflight

**Infrastructure and deployment · P0 · Medium · Open with external apply · Blocks reproducible deployment.** HLD-10. Depends on CCP-17 for runner choice and CCP-25 for namespace/storage/network approval.

- **Evidence and impact.** `deploy/k8s/app.yaml` references a `scip-inbox` PVC absent from `deploy/k8s/storage.yaml` and mounts an outbox `emptyDir` without a packaged producer. Deployment is single-replica/Recreate, with storage and dependency readiness still operator-defined. A standalone apply can leave the app pending and the producer unavailable.
- **Implement.** Make the required claims, producer sharing, app config and preflight explicit in the deployment package or approved overlays. Reuse pinned images, existing probes, NetworkPolicy and mount layout. Make readiness outcomes match dependency capability and document single-replica interruption and controlled rollback.
- **Verify.** Validate candidate manifests against an authorized staging context. Prove pod scheduling, mount and restart behavior, production-profile MCP bearer, correct Git/Zoekt/PG/Ollama and producer paths, deny/allow egress and reversible rollout. Check resource limits and collected probe evidence. G06/G07/G08.

### CCP-21 — Certify agent clients and staged adoption

**Testing and regression coverage · P1 · Medium · External · Blocks rollout of each corresponding agent.** HLD-70–72, 83–85, 89. Depends on CCP-02/03/09/10/11/12/13 for corresponding capability and CCP-18 for external identity.

- **Evidence and impact.** Protocol acceptance and `scripts/examples/mcp-context.py` demonstrate composing tools. Actual IDE/CLI, review event handler and on-call assistant behavior are unproven. This assessment leaves existing external agents alone.
- **Implement.** Reuse example scripts as wire contracts and confirm tool parameters, auth, model evidence and context size per client. Agent owners run shadow, early adopters, A/B and wider rollout with pre-agreed criteria and rollback.
- **Verify.** Record writing branch-head, review PR open/update, and RCA deployed incident smoke on actual clients. Report HLD metrics, including ≥70% review precision over approved counts, per-rule adjudication, writing retention/follow-ups/calls and RCA time/confirmation. G05/G11.

### CCP-22 — Run distributed fault, overload and cleanup drills

**Security and reliability hardening · P1 · Medium · Open with external cluster drills · Blocks resilience certification.** Operational, supports HLD-31 and HLD-33. Depends on CCP-01, CCP-04, CCP-14 and CCP-20.

- **Evidence and impact.** CI verified two independent application processes and crash recovery with shared dependencies. `IndexingService.stopWorkers` interrupts workers and recovery is durable. Cross-node partitions, disk full, connection loss and shutdown under load are untested with target topology.
- **Implement.** Reuse the durable lease, retry, lifecycle and GC paths. Address only faults observed in the drills. Validate one-replica behavior first, then multi-node storage and ownership if scaling is in scope.
- **Verify.** Exercise DB/Zoekt/Ollama unavailability, pod termination, queue pressure, disk/volume and network interruption in authorized staging. Assert no duplicate or stale publication, no cross-repo starvation at agreed load, bounded recovery, visible uncertainty, protected facts and eventual artifact convergence. G06/G09.

### CCP-23 — Decide and implement optional hybrid retrieval

**Optional improvements · P2 · Medium · Conditional · Outside initial launch gates until the benchmark triggers expansion.** HLD-73, 76. Depends on CCP-01, CCP-03, CCP-13 and CCP-25.

- **Evidence and impact.** Local vector search works and lexical Zoekt is independent. There is no ranking fusion/reranker or evidence that adding one benefits internal queries.
- **Implement.** Reuse exact scoped Zoekt, local vectors and model-space provenance. Behind a compatibility-preserving configuration, enable hybrid fusion and a local reranker only if approved gain and latency justify them. Reuse the core-only configuration and staged readiness from CCP-01.
- **Verify.** Frozen benchmark compares lexical+graph, vector and hybrid at equivalent ACL/revision scope, latency and token budgets. Record the enable/defer decision and verify optional-service isolation in either case. G05/G10.

### CCP-24 — Re-run exact-candidate engineering and release acceptance

**Testing and regression coverage · P0 · Small · Open · Blocks release sign-off.** Operational, validates all in-scope IDs. Depends on all applicable release blockers.

- **Evidence and impact.** CI-099 covers current source, while prior decisions and limitations refer to older snapshots or fixture environments. Applying a prior green run to a later candidate can hide integration and deployment regressions.
- **Implement.** Reuse CI gates, immutable candidate image digest and the [release checklist](RELEASE_CHECKLIST.md). Attach artifacts and evidence manifest from the exact candidate.
- **Verify.** All mandatory named gates pass with zero skipped cases, upstream and runtime evidence comes from authorized representative staging, security/operations owners sign residual risks, and branch/revision/digest/manifest match. G01–G11 as scoped.

### CCP-25 — Resolve pilot scope, source inventory and acceptance parameters

**External dependencies and blockers · P1 · Small · External · Blocks measurable pilot and authorized data use.** HLD-05, 28, 35, 56–57, 77, 90 and Q/K scope. No technical dependency.

- **Evidence and impact.** The HLD names push/PR/deploy, traces and several history sources, while the architecture figure is unavailable. The document leaves provider text/incident permissions, language scope and deployment feed open. Representative sizing, retention, PR timing and recovery thresholds are undefined.
- **Implement.** Product, agent, security and operations owners record the pilot cohort, event inventory, language/build systems, deploy metadata source, allowed history and rule sources, workloads, PR-ready threshold, error budget, supported DB upgrade baselines, availability and recovery targets, and needed access. Use the matrix scopes as defaults for planning.
- **Verify.** Accept a dated scope record containing one shared library, two consumers and a Kafka pair, plus owners and access prerequisites. Each open item has a decision, approved deferral or named external dependency. G05/G08/G09/G10.
