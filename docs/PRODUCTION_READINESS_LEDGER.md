# Production readiness ledger

**Historical engineering verification ledger.** The December 3, 2026 HLD assessment and delivery plan are current. Use the [assessment](PRODUCTION_ACCEPTANCE_REPORT.md) for the release verdict, the [backlog](DEVELOPMENT_BACKLOG.md) for all new work and the [progress ledger](IMPLEMENTATION_PROGRESS.md) for resume evidence. The fixture decisions below are retained at their original scope.

| Field | Value |
|---|---|
| Branch | `codex/production-context-evolution` |
| Local/remote HEAD | `0993498bd37a6d295a11ed17102e2bcbde9af73f` |
| Last green mandatory CI SHA | `0993498bd37a6d295a11ed17102e2bcbde9af73f` |
| Green CI URL | https://github.com/WynkLimited/Code-Context-Platform/actions/runs/46937467066 |
| Exact CI tests | Unit 389 + SharedLibraryImpactPostgresIT 5 + producer E2E + remaining IT gates; 0 failed / 0 error / 0 skipped |
| Overall decision | **CONDITIONAL GO** (feature-branch acceptance; not production deploy) |
| Working progress companion | `docs/IMPLEMENTATION_PROGRESS.md` |
| Operator handover | `docs/OPERATOR_CERTIFICATION_HANDOVER.md` |
| Reference repo (read-only) | `WynkLimited/MultiRepo-Code-Review-Agent` (MCP migration out of scope) |

Status vocabulary (this ledger):  
`NOT_IMPLEMENTED` · `PARTIALLY_IMPLEMENTED` · `IMPLEMENTED_UNVERIFIED` · `TEST_FAILED` · `BLOCKED` · `VERIFIED_PRODUCTION_READY` · `NOT_APPLICABLE_WITH_JUSTIFICATION`

---

## Resume checkpoint

**Current master-directive phase:** Incremental Graphify and five-family raw contract reuse have accepted CI evidence through b6dbfa4 (380 actual passed cases). Declared Maven reactor source/classpath intelligence is under consolidated validation. This metadata/source work executes no repository build plugins; enforced OS isolation remains required before new untrusted Gradle execution. Broader incremental dependency/semantic maintenance and later code phases remain actionable.

**Overall:** **NOT READY FOR PRODUCTION** — live-provider certification, complete incremental context/contract maintenance, complete reactor/Gradle intelligence, general cross-repository method chains, remaining language/contract coverage and required operational/deployment/benchmark/client acceptance remain open. Earlier chunk reuse/provenance and specific application recovery assertions have passed; do not reopen those without new evidence.

**Next executable actions (mandatory directive order):**

1. Finish integrated Maven reactor source/classpath validation; continue remaining incremental semantic/dependency maintenance.
2. Incremental contract/dependency maintenance and enforced OS isolation before enabling repository-controlled execution.
3. Complete Maven reactors and safe Gradle resolution, guided by early read-only reference inspection.
4. General bounded cross-repository method chains and independent parity acceptance.
5. Remaining contracts/security, representative performance/accuracy, real distributed/storage/PITR drills and actual advertised clients.

Docker Desktop now runs locally with isolated owned fixtures; lack of a daemon is no longer a blocker. The 16GB Mac is functional-test hardware, not the specified32GB representative pilot environment. External organizational approvals and representative deployment/client evidence remain distinct from actionable code gaps.

---

## Requirement register

### Context foundations

| ID | Category | Requirement | Status | Implementation | Evidence / next action |
|---|---|---|---|---|---|
| CTX-1 | Text index | Zoekt exact/regex search with evidence | VERIFIED_PRODUCTION_READY | `ZoektSearchService`, `ZoektIndexer` | CI b2346ee SharedLibrary IT |
| CTX-2 | Code graph | Graphify → PostgreSQL nodes/edges | VERIFIED_PRODUCTION_READY | `GraphifyIndexer`, `GraphifyPostgresIT` | Prior full extraction accepted; new incremental AST/global relink path awaits current exact-commit CI |
| CTX-3 | Contract/dependency index | REST/Kafka/Maven/proto contracts + links | PARTIALLY_IMPLEMENTED | extractors + shared IT links | Nested+cross-file OpenAPI `$ref` (1.3.0); Avro MCP evolution @ f905835 |
| CTX-4 | Semantic retrieval | Ollama embeddings + pgvector MCP | VERIFIED_PRODUCTION_READY | indexing chunks + `semantic_search` | CI a176f6e/b2346ee real Ollama; all subsequent seven-case PG gates retained |
| CTX-4A | Semantic chunk construction | Accurate source ranges, bounded structural/heading chunks | PARTIALLY_IMPLEMENTED | `JavaSourceText`, `BoundedTextChunks`, `IndexingService` | Original design PDF pp. 3–4; Java/source ranges, generator invalidation, 60-line fallback and Markdown/large YAML sections service-verified through dbffc97; tiny-piece merges and token-aware/blank-line splitting remain open |
| CTX-4B | Embedding provenance/reuse | Reuse unchanged chunks inside edited files with model/config identity | VERIFIED_PRODUCTION_READY | `EmbeddingSpace`, generation provenance, exact prior-generation chunk copying | Original PDF incremental promise; d26c48a and 7dacc9f actual PostgreSQL/Ollama gates verify digest/config guards, exact provider-call reduction, same-commit space rebuild and HTTP legacy-vector rejection; stable operator model provisioning remains required |

### MCP tools

| ID | Requirement | Status | Evidence |
|---|---|---|---|
| MCP-1 | `search_code` | VERIFIED_PRODUCTION_READY | SharedLibraryImpactPostgresIT Streamable HTTP |
| MCP-2 | `read_file` | VERIFIED_PRODUCTION_READY | Same + ACL denial |
| MCP-3 | `find_symbol` | VERIFIED_PRODUCTION_READY | Same |
| MCP-4 | `get_neighbors` | VERIFIED_PRODUCTION_READY | Same |
| MCP-5 | `semantic_search` | VERIFIED_PRODUCTION_READY | Same + Ollama |
| MCP-6 | `impact_analysis` | PARTIALLY_IMPLEMENTED | Java+Kotlin provider E2E green; proposed-change inputs / multi-hop incomplete |

### Repository lifecycle

| ID | Requirement | Status | Next |
|---|---|---|---|
| LIFE-1 | Onboard / mirror / index | VERIFIED_PRODUCTION_READY | CI shared fixture |
| LIFE-1A | Automatic webhook registration / GitHub App ingress | PARTIALLY_IMPLEMENTED | Automatic registration and central App ingress are implemented and CI-verified with controlled-provider fixtures at657f21a; actual provider installation/delivery certification requires approved credentials |
| LIFE-2 | Soft disable / re-onboard | VERIFIED_PRODUCTION_READY | GenerationRetentionPostgresIT |
| LIFE-3 | Authorized hard purge | VERIFIED_PRODUCTION_READY | CI b2346ee purge+reclaim |
| LIFE-4 | Cross-team re-onboard ACL depth | PARTIALLY_IMPLEMENTED | Expand ACL adversarial cases |

### Indexing reliability

| ID | Requirement | Status | Next |
|---|---|---|---|
| IDX-1 | Lease fencing / publication | PARTIALLY_IMPLEMENTED | GenerationRetentionPostgresIT lease expiry + fence; separate-JVM and full-application replica/crash fencing are CI-verified at657f21a; cross-host/network-partition acceptance remains open |
| IDX-2 | Durable jobs / permanent failure | PARTIALLY_IMPLEMENTED | Guarded retry metrics accepted; V13 exact requested/actual commit and successful-generation association plus full-application crash/recovery are CI-verified at657f21a; network-partition faults remain open |
| IDX-3 | Incremental ≡ full rebuild | PARTIALLY_IMPLEMENTED | Java edit/add/delete/rename, dependency marker, generator epoch and embedding-space rebuild assertions verified through b2d0b70; broader build/module/language variants remain open |
| IDX-4 | Zoekt orphan reconcile | VERIFIED_PRODUCTION_READY | Retention PG + unit |

### Cross-repository intelligence

| ID | Requirement | Status | Next |
|---|---|---|---|
| XRI-JAVA | Java→Java shared-lib impact | VERIFIED_PRODUCTION_READY | CI SharedLibrary IT |
| XRI-J2K | Java→Kotlin | PARTIALLY_IMPLEMENTED | Mixed fixture present; deepen |
| XRI-K2J | Kotlin→Java | VERIFIED_PRODUCTION_READY | CI Kotlin provider IT |
| XRI-K2K | Kotlin→Kotlin | VERIFIED_PRODUCTION_READY | CI Kotlin provider IT |
| XRI-VER | Version-pinned vs upgraded consumers | VERIFIED_PRODUCTION_READY | CI excludes upgraded consumer from semantic impacts |
| XRI-PROP | Proposed-change classification inputs | VERIFIED_PRODUCTION_READY | Optional @ToolParam; schema + MCP proposedChange through Streamable HTTP @ 19aa954 |
| XRI-HOP | Multi-hop / indirect callers | PARTIALLY_IMPLEMENTED | Re-export contract hops ≤3; bounded published intra-repository callers verified in ae417c1 CI; arbitrary cross-repository method propagation remains open |
| XRI-REACTOR | Declared Maven reactor source/classpaths | IMPLEMENTED_UNVERIFIED | Effective workspace models, mediated external closure, source isolation and Kotlin order; focused real-service generation transitions passed; consolidated CI pending |
| XRI-GRADLE | Gradle dependency resolution | PARTIALLY_IMPLEMENTED | Explicit unavailable coverage gap recorded; resolver still NOT_IMPLEMENTED |
| REF-IND | No MultiRepo coupling | VERIFIED_PRODUCTION_READY | `ArchitecturalIndependenceTest` unit gate |
| REF-PARITY | Functional parity matrix | PARTIALLY_IMPLEMENTED | See `docs/CROSS_REPO_IMPACT_PARITY_MATRIX.md` |
| CONTRACT-4 | Ambiguous relationship refresh | VERIFIED_PRODUCTION_READY | Dual REST providers → AMBIGUOUS; disable → clean relink @ 440a4ef |

### Security

| ID | Requirement | Status | Next |
|---|---|---|---|
| SEC-AUTH | API keys + dual-key rotation | PARTIALLY_IMPLEMENTED | Dual-key + admin status; PostgreSQL shared team limiter and real restricted-role contention assertions verified in 5c83562 CI |
| SEC-ACL | Cross-team tool isolation | VERIFIED_PRODUCTION_READY | Shared IT all six tools |
| SEC-SSRF | Git/Maven URL guards | PARTIALLY_IMPLEMENTED | Loopback/metadata Maven host rejection unit green; HTTP redirect residual needs NetworkPolicy |
| SEC-SANDBOX | OS compiler sandbox | PARTIALLY_IMPLEMENTED | Env scrub + kotlinc allowlist; cgroup/seccomp BLOCKED pending OS |
| SEC-WH | Webhook replay + timestamp freshness | VERIFIED_PRODUCTION_READY | HMAC + delivery-id PG dedupe + head_commit age @ f0a36ad |

### Operations

| ID | Requirement | Status | Next |
|---|---|---|---|
| OPS-METRICS | Domain meters + alert YAML | PARTIALLY_IMPLEMENTED | Structured servlet correlation verified in df9b83d CI; scoped worker identity service-verified at 69b5f3d; live scrape/alerts remain open |
| OPS-BACKUP | Scripts + docs | PARTIALLY_IMPLEMENTED | Logical restore CI verified at 0ec1591; production WAL/PITR and volume/application recovery remain external |
| OPS-K8S | Manifests | PARTIALLY_IMPLEMENTED | Cluster smoke BLOCKED |
| OPS-PERF | Pilot ≤1 min searchable | PARTIALLY_IMPLEMENTED | Representative benchmark open |

### Validation

| ID | Requirement | Status | Evidence |
|---|---|---|---|
| VALID-CI | Mandatory Java21 + PG ITs | VERIFIED_PRODUCTION_READY | 10d5460: 303 unit + nine PostgreSQL + one actual HTTPS case; five shell tests and actual logical restore passed |
| VALID-INDEP | Build without MultiRepo present | VERIFIED_PRODUCTION_READY | `ArchitecturalIndependenceTest` + pom has no MultiRepo deps |

---

## External blockers (continue other work)

| Blocker | Required operator action | Affected IDs |
|---|---|---|
| Production service/volume environment | Supply staging services and persistence; local Docker absence is covered by mandatory CI for fixture acceptance | OPS-K8S / full application DR |
| Production worker kernel/container policy certification | Supply the approved execution environment; launcher/enforcement implementation remains an actionable code gap, not an external-only blocker | SEC-SANDBOX |
| Isolated PG for PITR | Provision restore environment | OPS-BACKUP |
| K8s staging cluster | Deploy smoke | OPS-K8S |
| Real Cursor/Claude/Windsurf clients | Client lab access | MCP client compatibility |
| Org security / pilot approval | External gate | Final release |

---

## Evidence log (recent)

| SHA | What | CI |
|---|---|---|
| `a176f6e` | Mandatory gates first green (199 unit + 4 PG) | 45590165866 success |
| `5eda7e6` | Kotlin provider + hard purge (failed IT asserts) | 45604442981 failure |
| `b2346ee` | Kotlin+purge CI green (216 unit, 2 shared IT) | 45629807050 success |
| `9bd5059` | Ledger evidence + rate-limit config | docs push |

---

## Final production decision (current)

**NOT READY FOR PRODUCTION**

Technical pilot slice (six MCP tools, Zoekt, Graphify, Ollama, Java+Kotlin provider impact, hard purge) is CI-verified. Remaining PARTIAL/BLOCKED items above prevent `VERIFIED_PRODUCTION_READY`.


## Codex recovery from local Cursor handover

Verified the existing checkout root, branch `fix/jackson3-postgres-acceptance`, clean tree and full SHA `c17b5e6c3792b803b85b4f18c3ceca6454fa07b0` before editing. Remote branch matched that SHA. Read `.agent-handover/GIT_CHECKPOINT.txt`, the three root Cursor JSONL transcripts, the compaction record and relevant subagent reports. The last Cursor tool record is an interruption immediately after the Gradle coverage-marker checkpoint; do not restart older CI failures already repaired in that history. All unresolved rows above remain open. Continue in this checkout without new clones, worktrees or branches.

Checkpoint evidence: [CI 45668813364](https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45668813364) succeeded on exactly c17b5e6. Downloaded Surefire reports confirm **233 unit tests + 6 PostgreSQL cases**, all passed with no failures/errors/skips (3 shared-library, 1 Graphify, 1 retention, 1 least-privilege). Unchanged local Java21 baseline passed 233 tests (39.009s). Initial sandboxed run had five Mockito self-attach initialization errors; the identical suite passed with required execution permissions. No tests were removed or skipped.

### XRI-GRADLE: coverage versus freshness

Status: **PARTIALLY_IMPLEMENTED**. Gradle dependency resolution remains NOT_IMPLEMENTED; the checkpoint records an explicit unavailable marker. Corrected `PostgresContractIndexStore.freshness`: that recognized repository coverage marker no longer makes a newly indexed snapshot perpetually STALE. `hasCoverageGaps` remains true. Actual extractor version drift, missing/unknown extractors, failed markers, old generator versions and invalid index hashes retain their stale/invalid behavior. Four regression tests in `ContractIndexFreshnessTest` cover those distinctions. Focused coverage/freshness suite: 6 passed. Next: implement safe Gradle dependency resolution separately; do not run untrusted build lifecycles to fill the gap.

### IDX-1/IDX-2: independent JVM failure-recovery fixture

Status: **IMPLEMENTED_UNVERIFIED** for this new integration fixture; the overall reliability requirements remain PARTIALLY_IMPLEMENTED. `RepositoryLeaseProcessPostgresIT` starts independent JVM workers using the production lease manager and a real isolated PostgreSQL schema. It checks heartbeat job timestamp renewal; busy rejection in a second JVM; expired owner rejection during a fenced publication transaction; preservation of the newer published generation; forced worker kill and subsequent expiry/recovery by another JVM. Production lease/heartbeat defaults remain five minutes/thirty seconds. Only the package-scoped test constructor uses three-second/two-hundred-millisecond timings. The production constructor has explicit Spring wiring. Worker logs exclude credentials passed through environment variables and are retained under `target/lease-process-logs`; CI uploads them and requires exactly one passed, unskipped process-recovery case.

Combined Java21 unit suite (new IT compiles but is not selected by default): **237 passed, 0 failures/errors/skips**, 41.349s. `git diff --check` and CI YAML parsing passed. This is not a claim that the process-recovery PostgreSQL test ran. The fixture tests separate lease/publication workers, not full application-instance indexing or OS/network fault partitions. Those broader requirements remain open.

Git publication blocker: automatic approval review rejected the attempted commit because it considers prior commit/push authorization superseded. The entire rejected command did not execute; no commit/push occurred. The user subsequently authorized publication with “push it”. Commit/push only this existing feature branch, dispatch CI for its exact SHA and record actual recovery-test results. The green c17 run predates these local changes.

## Autonomous continuation — 2026-11-26

User authorization now covers scoped validated commits, pushes exclusively to this branch, workflow dispatch and CI repair cycles. No force-push, merge or production deployment is authorized. This supersedes the historical publication blocker recorded above.

**Accepted checkpoint:** run https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45673489850 succeeded for exact SHA `bee5d607adbed433b549854a50a526861d9096d9`. Downloaded artifact XML records **237 unit + 7 PostgreSQL tests passed**, zero failures/errors/skips. PostgreSQL classes: SharedLibraryImpactPostgresIT 3; GraphifyPostgresIT 1; GenerationRetentionPostgresIT 1; ProductionDatabaseLeastPrivilegeIT 1; RepositoryLeaseProcessPostgresIT 1. The latter executed renewal, contender rejection, expired-owner publication fencing and forced process termination/recovery. This is separate-JVM lease/publication evidence, not full application-instance or network-partition certification. Artifacts retained under ignored `target/ci-bee5d60-reports`.

**XRI-HOP slice:** `PublishedCallerChainResolver` walks exact resolved V5 edges backwards from a directly impacted method inside the consumer's captured published generation and commit. Every query enforces enabled repository and authenticated team ACL. Bounded to three edges, 100 returned callers and 100 SQL queries; cycles terminate; budget/depth flags are explicit. Evidence includes ordered symbols, files/lines, generation, provider symbol, dependency/version, confidence and baseline compatibility. Caller reachability remains advisory and never asserts current/behavioural breakage. Existing direct impact list/assertions and `methodChainMultiHopSupported=false` remain intact because arbitrary cross-repository propagation is still unsupported.

Local Java21 full suite before the final additional signature fixture: **241 passed**, zero failures/errors/skips (48.725s); final focused resolver suite **5 passed**, including real JavaParser two-parameter canonical signatures. PostgreSQL/HTTP MCP fixture now requires exactly two upstream callers, exact paths/generation/commit and compatibility, and denies unauthorized teams and incorrect generations using production SQL. These new service assertions are **IMPLEMENTED_UNVERIFIED** until the next exact-SHA CI. Overall status stays NOT READY FOR PRODUCTION.

**Context reconciliation:** recovered the original master directive and Cursor checkpoint/transcripts. `CONSOLIDATED_REQUIREMENTS.md`, `CURSOR_TO_CODEX_HANDOVER.md`, `IMPLEMENTATION_GAP_ANALYSIS.md` and `EXECUTION_CHECKPOINT.md` were not found in this checkout (including hidden handover paths). Their contents cannot be claimed as reviewed. This ledger and the recovered master directive remain the available requirement sources. Resume next with CI verification for this caller-chain slice, then remaining actionable gaps; full application concurrency, Gradle, performance, OS containment, staging and DR remain open.

### Shared request-budget slice — 2026-11-26

SEC-AUTH remains **PARTIALLY_IMPLEMENTED** pending service evidence and the broader rollout security gates. Positive `RATE_LIMIT_PER_MINUTE` budgets now default to PostgreSQL via `RATE_LIMIT_STORE=postgres`, using one atomic UPSERT per initial authenticated request and database minute boundaries. V11 adds only team/window/counter data, with no key material; applied migrations V1–V10 were not rewritten. Shared state survives instance replacement. Explicit memory mode remains single-process only. Budget-store failure fails closed with generic HTTP 503; exhausted budget returns 429. No authentication, origin, CSRF or async-dispatch policy changed.

`RateLimitGateTest`: **6 passed** including existing 429 checks, safe 503, invalid backend rejection and disabled-store behaviour. Complete Java21 suite: **244 passed**, zero failures/errors/skips, 40.310s. YAML parsed and `git diff --check` passed. Added real PostgreSQL restricted-role contention checks to `ProductionDatabaseLeastPrivilegeIT`: two independent gates and 32 concurrent calls consume exactly the eleven remaining requests, counter saturation, per-team isolation, exhausted state after gate replacement, expired-window reset, and one row per team. The fixture pins a future minute to avoid crossing a real minute boundary during contention; production uses database time. Full application migration assertion now requires V11. These PostgreSQL changes are **IMPLEMENTED_UNVERIFIED** until exact-SHA CI completes.

Caller-chain CI currently running at https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45676005931 for `ae417c137622958072b15e39d1300dd2255ef885`. An accidentally duplicated dispatch (45676022642) was cancelled; no gate was bypassed on the retained run. Next: verify this run, publish the validated shared-budget slice and verify its mandatory workflow, then continue remaining actionable requirements. Logical backup/restore scripts exist but only have prior dry-run evidence; an isolated CI logical restore drill is an actionable step independent of the externally blocked production WAL/PITR/staging drills.

### Caller-chain CI evidence and logical restore drill — 2026-11-26

`ae417c137622958072b15e39d1300dd2255ef885` passed https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45676005931. Downloaded XML: **242 unit + seven PostgreSQL cases passed**, no failures/errors/skips. SharedLibraryImpactPostgresIT requires exact two-hop caller paths and unchanged direct Java/Kotlin impacts through authenticated HTTP MCP; PostgreSQL ACL/wrong-generation negative assertions executed. XRI-HOP remains PARTIALLY_IMPLEMENTED for arbitrary cross-repository method propagation. Shared-budget 5c83562 CI is running at 45676795836.

OPS-BACKUP: repaired logical script integrity/failure handling and added a mandatory disposable PostgreSQL 17 restore drill. Backups have private unique directories, checksum sidecars, explicit user/password environment support and failed-dump removal. Restore validates checksum before any database access, performs an atomic fail-fast restore and raises on missing tables/extensions/history. The old boolean SELECT could return false without failing; this defect is corrected. CI uses actual version-matched pg_dump/pg_restore, compares every public table's count/content fingerprint plus a pre-mutation JSON/vector witness in a separate database, and retains the transcript. Five local shell boundary tests passed, `bash -n`, workflow YAML parsing and `git diff --check` passed. **IMPLEMENTED_UNVERIFIED** for the real restore until exact-SHA CI executes. This closes no WAL/PITR, volume-recovery, production capacity/RPO/RTO or restored-application MCP requirement. Continue other independent actionable requirements while CI runs.

### Shared-budget CI and structured servlet correlation — 2026-11-26

Shared-budget commit `5c835622803087a7445ed1693dd8dc1b00483c88`: PR run https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45676761869 passed. Downloaded XML: **244 unit + seven PostgreSQL cases**, no failures/errors/skips. Migration V11 under restricted role and actual concurrent budget tests executed. A later manual dispatch of the same SHA also passed; future pushes already trigger the open PR workflow, so inspect that run instead of dispatching a duplicate. Restore-drill commit `0ec1591db98c40a5e75334bce083adcc596bcce4` is under PR CI at 45677646972.

OPS-METRICS remains PARTIALLY_IMPLEMENTED. Added server-owned UUID response/request correlation before security and explicit REQUEST/ASYNC/ERROR dispatch registration; restoration of MDC after exceptions prevents cross-request leakage. Console logs use the installed Boot 4 Logstash structured formatter. Only dispatch/status/async/elapsed fields are recorded, not URI/header/query/source values. Three focused tests and **247 full Java21 unit tests passed**, no failures/errors/skips (40.231s). The existing PostgreSQL fixture additionally requires UUID correlation on every MCP exchange, preserving all authentication/tool/impact assertions. Service execution awaits next CI. Scope is servlet dispatch threads; arbitrary Reactor/tool/background propagation is not yet provided, and no distributed tracing is claimed. Staging scrape/alert validation remains externally blocked.

### Rolling-budget follow-up and resume checkpoint — 2026-11-26

Found a configuration-rollout edge case in the first shared-budget UPSERT: saturating at each replica's configured limit could let a lower-limit replica reduce a higher count. The counter now saturates at the common bound `2147483648`, strictly above every supported positive Java integer budget, and never rewinds within a window. PostgreSQL regression checks explicitly exercise a lower-limit replica and the universal saturation bound before expiry. This is an additional robustness fix; the previous green fixture used uniform configuration. Full Java21 suite after this correction: **247 passed**, zero failures/errors/skips, 42.441s; new SQL assertions await next exact-SHA CI.

Structured logging was moved from the production-only YAML document to the common document so actual test-profile CI also exercises the formatter. Multi-document YAML placement was checked explicitly. Current operational scope remains partial. Pending PR runs: restore 0ec1591 → 45677646972; initial correlation 6f3a0fb → 45678358611. Preserve both successful baselines and inspect outcomes; use automatic PR runs for subsequent pushes, with no duplicate dispatch. Next functional gaps remain XRI-HOP cross-repository method propagation, Gradle safe dependency resolution, and broader contract schema/compatibility semantics. External production staging, WAL/PITR, representative pilot capacity and OS containment are still not certified. Do not stop after a green slice or claim overall readiness.

### Accepted recovery/observability evidence and OpenAPI scalar domains — 2026-11-26

`df9b83d7b8bcfb4cec274779cbd5cd5116c24b69` passed https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45678687700. XML: **247 unit + seven PostgreSQL cases passed**, zero failures/errors/skips; five shell boundary tests and actual logical restore gate also passed. The restricted-role PostgreSQL fixture verified monotone counters across lower-budget replicas and the universal saturation bound. Parsed actual Maven log JSON: **44 HTTP dispatch events with valid UUID request_id**. Thus common-profile structured logging and actual authenticated/rejected MCP correlation are service-verified. `0ec1591` restore transcript additionally shows all public table content/count fingerprints matched, including populated semantic symbols/edges and saved impact data, plus the pre-mutation JSON/vector witness. This is CI fixture recovery evidence only, not production WAL/PITR or RTO/RPO certification.

**Contract enum slice:** confirmed scalar OpenAPI enums previously normalized to literal `enum`, losing value-set changes from both signature and content hash. `ScalarEnumDomain` preserves canonical, delimiter-safe finite values; duplicates/order and numeric spelling normalize consistently. Request-domain narrowing and response-domain widening are BREAKING; inverse movement is backward compatible within the supported explicit scalar/format domain. Finite/unrestricted transitions follow the same inclusion rule. Required-field changes cannot be hidden by a compatible enum movement; response required→optional is breaking. Kafka's existing cardinality policy remains unchanged.

Explicitly unsupported null/mixed/object/oversized enum domains and extra scalar validation become hashed opaque tokens with `schemaComplete=false`; changed opaque domains remain UNKNOWN. Array-contained enum evolution is UNKNOWN until its structural semantics are modelled. These limitations are not compatibility proofs. REST extractor version is 1.4.0 and compatibility rules 1.8.0; existing persisted indexes need reindexing under the standard freshness rules. No database migration or historical migration rewrite is involved. Normalization follows the OpenAPI schema/enum constraints at https://spec.openapis.org/oas/v3.0.4.html#schema-object; direction-aware inclusion is this platform's documented compatibility policy.

Nine new regression cases cover request/response directions, unrestricted transitions, punctuation/Unicode, numeric equivalence, unsupported constraints/domains, array limits and combined cardinality changes. Final focused extraction/compatibility suite: **58 passed**. Complete Java21 suite: **256 passed**, zero failures/errors/skips (37.705s). The shared PostgreSQL test now requires both enum request-narrowing and response-widening BREAKING changes through actual HTTP MCP without changing its original exact consumer/security/indexing assertions. Those new service assertions are IMPLEMENTED_UNVERIFIED until next exact-SHA CI.

**Persistent context:** recovered master directive is now also retained locally in ignored `.agent-handover/RECOVERED_MASTER_DIRECTIVE.md`, alongside the original Cursor transcripts. Continue in this checkout and branch only. Next: verify enum CI, then remaining multi-module Maven correctness/performance, safe Gradle resolution, full cross-repository caller propagation, worker correlation and operational/capacity requirements. A new concrete scalability observation is repeated reactor effective-model construction (quadratic work); module source visibility and sibling dependencies also require focused examination before changing them. These are actionable code gaps, not external blockers. Production remains NOT READY.

### Reactor model construction — 2026-11-26

`MavenClasspathResolver` formerly rebuilt all reactor effective models inside every module loop, in addition to each module's own model. It now constructs each model once in a per-resolution local map and reuses the coordinate set; no state survives into another repository or commit. This removes the explicit N² outer-loop model reconstruction without changing dependency repository policy or executing build plugins. A real 12-child-module + parent fixture uses an approved local artifact repository, BOM imports and inherited dependency versions, then changes the parent BOM version and resolves again with the same resolver. All modules select the correct new artifact rather than reusing the previous commit's model. Focused MavenClasspathResolverTest: **4 passed**, no failures/errors/skips. This is functional and algorithmic evidence, not a measured production indexing latency improvement. Positive sibling-source classpaths and module visibility remain open. Enum df26d13 PR CI is running at 45680364704; continue monitoring it.

### Maven policy boundary regressions — 2026-11-26

Enum commit `df26d13493d8378776f888b1546f7c8cb0090a12` passed https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45680364704. Downloaded XML: **256 unit + seven PostgreSQL cases passed**, no failures/errors/skips. Both new OpenAPI enum classifications executed through authenticated HTTP MCP. Script boundary and real logical restore gates also passed.

Reproduced four Maven trust-boundary failures with controlled temporary fixtures, without touching the reference repository or any real private file: (1) an artifact descriptor injected an unapproved file repository and resolution incorrectly succeeded; (2) a parent relative path outside the snapshot was consumed; (3) an approved BOM path followed a symlink to an outside file; (4) changing a repository URL while retaining its ID still trusted an artifact in the shared local cache. Pre-fix failures are retained in `/tmp/ccp-descriptor-before.log`, `/tmp/ccp-model-containment-before.log`, `/tmp/ccp-cache-revocation-before.log`.

Fixes: ignore artifact-descriptor repositories on the actual Aether session; contain Maven ModelSource2 related-parent reads; require symlink-free approved model files and exact reactor GAV matching; bounded secure XML validation (16 MiB, 128 levels, no DOCTYPE/entities/XInclude); isolate local artifact caches by policy epoch plus ordered operator repository URLs/IDs/host sets. Previously unscoped cache content is not reused. Generator 1.7.0 makes old persisted contract evidence stale until reindexing. Existing approved local artifact resolution, 12-module parent/BOM inheritance, version changes across commits and exact Money signatures still pass. Nine focused Maven tests passed, including actual Aether downloads and cache reuse/revocation rather than mocks. These fixes do not establish OS containment, private-egress enforcement or support for HTTPS parent/BOM model fetching; those remain open.

Full Java21 suite after Maven policy/model/cache corrections: **262 passed**, zero failures/errors/skips, 39.057s. `git diff --check` passed. PostgreSQL acceptance for these changes remains pending automatic PR CI after publication of the scoped model-cache and security commits. Continue with exact-SHA CI validation, then HTTPS parent/BOM model support and correct declared reactor source visibility, without relaxing the repository allowlist or running untrusted Maven/Gradle build lifecycles.

### Secure HTTPS parent/BOM support — 2026-11-26

`78f033922af1b8f955bb36a4794886372bf19be9` passed https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45682228272. Downloaded XML: **262 unit + seven PostgreSQL cases passed**, zero failures/errors/skips; script and actual logical restore gates passed. Thus the prior model/cache/policy regressions and core HTTP MCP/rollback scenarios are accepted at this SHA.

Implemented approved HTTPS parent/BOM fetching using the actual RepositorySystem, contained cached models and a per-resolution model budget/cache. Actual network testing against Maven Central resolves Apache parent 35, JUnit BOM 5.11.4, commons-lang3 3.17.0 and transitive jars, then binds exact StringUtils/Assertions calls. The first real run exposed missing JDK-profile activation input (`Failed to determine Java version for profile jdk9+`); corrected using only five nonsecret JDK/OS properties. Private JVM/environment properties and host Maven settings are not imported; unresolved coordinates fail closed.

Maven Resolver modules upgraded together from 1.9.22 to 1.9.26 because the supported HTTP redirect-denial switch is available in the patch line. `dependency:tree` confirms all eight Resolver modules at 1.9.26, with existing Maven provider/model-builder 3.9.9 unchanged. Actual HTTP transport test proves 302 refusal and zero requests to the target; production HTTPS/host/private-address checks are preserved. Supported switch documented at https://maven.apache.org/resolver-archives/resolver-1.9.26/configuration.html. DNS-to-connect race/egress enforcement remains a separate platform boundary.

A new controlled corruption test reproduced warning-only checksum acceptance before the policy change (`/tmp/ccp-checksum-before.log`). Downloads now use FAIL checksum policy. Both mismatched and absent checksum variants fail, including retries against the same cache. Policy epoch 3 avoids reusing earlier transport-policy caches; generator 1.8.0 invalidates older persisted evidence, and V6 metadata names the actual resolver/policy version. No applied migrations were changed.

Final focused validation: **13 passed** (11 Maven classpath/policy tests, one actual redirect transport test, one actual HTTPS integration). Complete default Java21 suite: **265 passed**, zero failures/errors/skips, 41.807s. POM parsed, dependency tree inspected, CI YAML parsed and `git diff --check` passed. CI now requires exactly one successful/unskipped MavenRemoteModelIT in addition to all existing gates. This new gate is IMPLEMENTED_UNVERIFIED in CI until the next pushed SHA passes; local real HTTPS execution has passed. Full private-repository authentication, declared reactor sibling-source visibility, transitive scope correctness, bounded aggregate transfers, Gradle and arbitrary cross-repository caller propagation remain actionable; no overall readiness claim.


### Semantic input integrity — 2026-11-26

**Accepted preceding baseline:** exact SHA `fc6026f6f998efb34a6a64af20a2b90a82e2e697`, run https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45685301216 succeeded. Downloaded Surefire XML contains **265 unit + seven PostgreSQL + one real HTTPS case**, all successful with zero skips; shell boundary and actual logical restore gates also passed. This verifies the previously pending secure HTTPS parent/BOM gate.

Reconciled the complete 14-page original design PDF (`Code-Context-Platform-How-Context-Is-Built-and-Used.pdf`, Nov 22 design) against current code. Its chunking, edited-file chunk reuse, webhook onboarding and pilot criteria are product requirements, not evidence that this implementation satisfies them. Prototype latency/capacity figures are not production measurements. Split CTX-4 so accepted semantic retrieval remains verified while incomplete construction/reuse requirements stay visible.

**Implementation:** real HTTP request regression reproduced ignored `spring.ai.ollama.embedding.num-ctx` under Spring AI 2.0.2. Provider property metadata lacks this binding; generic embedding options also lose provider defaults during its merge. `OllamaEmbeddingConfiguration` supplies one model using the existing auto-configured API, preserves model/keep-alive, model initialization and observation settings, explicitly sets context and refuses silent truncation. A request adapter translates generic options to provider options. Wire assertions require configured model, context, keep-alive and `truncate=false`, not just a bean's presence.

Java chunks now slice original AST source ranges, retain associated documentation and actual physical line numbers, and include the declaring class in method chunk identity. Overlap shrinks when necessary to obey the character budget; terminal delimiters do not invent lines; long-line fragmentation preserves surrogate pairs. Node identities/ranges and public MCP contracts are unchanged. Generator 1.9.0 invalidates earlier cached source chunks without deleting the last published generation; a new acceptance case poisons a legacy chunk while retaining unchanged Git blob records and requires a clean rebuild. A separate persisted inline-method assertion requires exact original text and line 3→3.

**Validation:** eleven focused regressions and complete Java21 default suite **276 passed**, zero failures/errors/skips (46.889s). `git diff --check` passed. New PostgreSQL range/generator assertions are **IMPLEMENTED_UNVERIFIED** until the exact-SHA CI passes. No local PostgreSQL acceptance claim; Docker service execution remains on CI. No migrations, authentication, tool registration or reference repository changed. Full token-aware chunking, tiny-piece merging, Markdown/config sections, model digest/config provenance and edited-file chunk reuse remain open, not external blockers. Overall NOT READY FOR PRODUCTION.


### Bounded-memory artifact hashing — 2026-11-26

Reproduced a real `OutOfMemoryError` in production artifact hashing with a 64 MiB file and a separate JVM limited to 24 MiB heap. Resolver previously used `Files.readAllBytes` for every persisted dependency checksum despite accepting artifacts up to 512 MiB. It now hashes through a fixed 64 KiB buffer with a no-follow input stream. The existing 512 MiB bound remains enforced before reading and is also checked during streaming, covering file growth. SHA-256 contents, persisted fields and resolver policy/version remain unchanged; no generator or migration change is needed.

Three new regressions exercise the constrained child JVM with an independently computed exact digest, the standard SHA-256 `abc` vector and an equal-size content change, plus sparse oversized-file rejection. Focused suite **15 passed**, including actual HTTPS Maven resolution. Complete Java21 default suite **279 passed**, zero failures/errors/skips (41.486s); `git diff --check` passed. This demonstrates bounded hash-buffer memory, not bounded Maven network downloads, aggregate classpath size or production capacity. Those separate requirements remain open. Preceding semantic-input CI for `edfd9df` is running at https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45751313386; new PostgreSQL assertions remain pending until the actual run completes.


### Durable worker log identity — 2026-11-26

Indexing attempts now establish a worker-local logging scope with typed UUID job/repository IDs and numeric attempt; the actual synchronized 40-character Git commit and generation UUID are added when known. Structured start/finished events delimit each dispatch, including busy/retry/error exits; finished does not assert successful publication. The scope clears unrelated inherited context, including servlet request identity, and restores the original thread context through try-with-resources. It never copies request headers, arguments, query parameters or source. Existing lease/publication/retry decisions are unchanged.

Three new tests verify exact allowed initial fields, exceptional cleanup/restoration, rejection of unsafe identities and sequential reuse of a real executor thread without previous commit/job leakage. Focused **3 passed**; complete Java21 default suite **282 passed**, zero failures/errors/skips (40.703s); `git diff --check` passed. Actual structured worker events in CI remain IMPLEMENTED_UNVERIFIED until inspection of the next exact-SHA service log. This is durable-job correlation, not arbitrary Reactor propagation or distributed tracing. No migrations/security/tool contracts changed. Source-integrity and checksum PR runs remain in progress; do not claim their new PostgreSQL assertions accepted yet.


### Semantic integrity accepted in services — 2026-11-26

Exact SHA `edfd9df399bffd18d8603bcf923d0c5a7418588d` passed https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45751313386. Downloaded artifact `target/ci-edfd9df-reports` has **284 successful test cases: 276 unit + seven PostgreSQL + one real HTTPS**, zero failures/errors/skips. SharedLibraryImpactPostgresIT has three passed cases and executed the new inline source-content/line assertions and legacy-generator rebuild assertions, together with existing six-tool registration, authentication, real HTTP impact, incremental equivalence and rollback scenarios. Actual Ollama requests under the application-owned model completed. Five shell tests and the real PostgreSQL logical restore passed, preserving all public-table fingerprints and the pre-mutation JSON/vector witness. This closes the pending service validation for the semantic-integrity slice; broader model provenance, reuse and chunking requirements remain partial.


### Fallback source windows — 2026-11-26

Original design's 60-line fallback with ten-line overlap is now applied to FILE chunks, including unsupported languages and parser fallback. Java structural method/class chunks retain their structural boundaries and existing character limit. `BoundedTextChunks` enforces both bounds, reduces overlap when required by character size, advances even for a one-line budget and retains exact physical ranges. Generator 1.10.0 rebuilds prior chunk epochs through the accepted invalidation path.

Two additional regressions require exact windows 1–60, 51–110 and 101–121 for 121 short lines and single-line window progression. Focused **5 passed**; complete Java21 default suite **284 passed**, zero failures/errors/skips (40.881s). The provider fixture now includes a tracked plain-text file and requires those exact PostgreSQL-persisted windows. Those new service assertions remain IMPLEMENTED_UNVERIFIED until the next exact-SHA CI. Existing impact, tool, security and rollback assertions remain intact. `git diff --check` passed. This does not implement Markdown/config sections, tiny structural merges, exact token counting or model provenance/reuse; CTX-4 remains partial.


### Worker identity and streaming hashes accepted — 2026-11-26

`1b4d1b12abf9713c587e380d5287f35bf8f67b31` passed https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45751591552: downloaded XML **279 unit + seven PostgreSQL + one real HTTPS passed**, zero failures/errors/skips. `69b5f3df3ce3d4131a7df30b9a39d4cd0235b32e` passed https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45751860449: **282 unit + seven PostgreSQL + one real HTTPS passed**, same zero counts. Both include successful shell and real logical restore gates. The latter's actual service log has **48 structured job dispatch events** with validated UUID job/repository IDs, positive attempts and no inherited request_id; 22 include synchronized commit and generation IDs. Start, busy/failure and completion paths all retain the existing publication/fencing acceptance. Artifact directories: `target/ci-1b4d1b1-reports`, `target/ci-69b5f3d-reports`.

### Markdown and configuration section chunks — 2026-11-26

`DocumentChunks` uses CommonMark 0.32.0 block source spans for top-level ATX/setext headings; headings inside fenced/indented code and quotations do not split document sections. Preamble and physical blank lines are retained. Large YAML/JSON configuration uses parser source marks for top-level mapping sections without object construction or reserialization; small configuration stays one character-bounded chunk. Composition has explicit depth, alias and code-point budgets; malformed/nonmapping input retains safe fallback windows. Raw source text is embedded, not executed or fetched. CommonMark block/inline nesting are explicitly bounded at 100. Parser source-span API/release was checked against https://github.com/commonmark/commonmark-java and its changelog; the actual released artifact resolved successfully.

A focused regression found loss of a real trailing blank line at a section boundary. Fixed source-slice termination while preserving the original exact line assertions. Six new cases cover heading/code/quotation/preamble distinctions, a single long heading section, large YAML raw source/coordinates, small multi-line configuration and malformed fallback. Focused combined suite **11 passed**; full Java21 default suite **290 passed**, zero failures/errors/skips (42.611s); `git diff --check` passed. Generator 1.11.0 invalidates older chunk epochs. The real PostgreSQL provider fixture additionally requires exact Markdown and large-configuration section ranges; these new assertions remain IMPLEMENTED_UNVERIFIED until the next exact-SHA CI. Fallback e5566ec CI is still running. Tiny structural merges, tokenizer-aware/blank-line splitting, model provenance and edited-file chunk reuse remain actionable; no overall readiness claim.


### Document chunk gates accepted — 2026-11-26

`e5566eccbf9729da2280779fc2e9a9c8fbe86337` passed https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45752085930: **284 unit + seven PostgreSQL + one real HTTPS**, zero failures/errors/skips, with the exact 60-line persisted-window assertion. `dbffc97c67c6d8d155aea78aebcc867383f56d25` passed https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45752620646: **290 unit + seven PostgreSQL + one real HTTPS**, same zero counts, with exact Markdown and large-YAML persisted source ranges. Both passed shell and actual logical restore gates. Artifacts downloaded under `target/ci-e5566ec-reports` and `target/ci-dbffc97-reports`. These results close the preceding pending document-window service checks.

### Model provenance and edited-file chunk reuse — 2026-11-26

V12 is a new additive migration (V1–V11 unchanged), recording generation `embedding_fingerprint` and JSON metadata. The application obtains the configured model's actual digest from Ollama `/api/tags` and fingerprints it with canonical model name, expected dimensions, configured context, truncation policy and request-policy epoch. Missing/ambiguous/malformed provenance fails closed. The provider is checked again before publication and after semantic query completion. It does not rely on a mutable model tag alone. JSON metadata stores the digest and effective configuration without server credentials or source. Keep model provisioning immutable while serving/indexing; before/after checks are not a transactional model-management API or a guarantee against an administrator swapping a tag away and back during one operation. Different serving replicas must use the same model/options.

An edited file is still parsed into current source chunks and gets current nodes/line ranges. Matching chunk text/hash from the same repository, exact prior generation and embedding fingerprint reuses only its vector; changed/new chunks call actual Ollama. No cross-repository or arbitrary filesystem vector cache is used. Generator or embedding-space changes disable old-file copying; an embedding-space change also prevents same-commit job short-circuiting. Failed candidates retain the last published generation. Semantic search enforces team ACL, enabled repository and exact embedding space; legacy/mismatched authorized indexes produce an explicit reindexing error before embedding/searching, rather than mixing vectors or silently returning empty results.

Five new identity/search regressions plus expanded actual Ollama tags wire tests passed (focused **8**). Final complete Java21 default suite: **295 passed**, zero failures/errors/skips (38.883s). Workflow YAML and `git diff --check` passed. New real-service assertions require exactly three embedding calls for the changed method plus added file while reusing the edited file's unchanged class chunk; a forced embedding-space mismatch must re-embed every chunk at the same commit. HTTP MCP additionally rejects legacy fingerprint-null vectors and retains positive semantic retrieval and all original impact/security checks. These new PostgreSQL/Ollama and V12 restricted-role migration assertions are **IMPLEMENTED_UNVERIFIED** until the next exact-SHA CI. No local database success claim. No model mutation is performed against a real server by the test; it mutates only isolated fixture metadata and uses controlled wire-server mutation in unit coverage. Production model-rollout, staging/performance and broader remaining requirements remain open.


### Guarded permanent-failure metrics — 2026-11-26

Reproduced a false counter increment: two stale/duplicate attempt callbacks matched zero guarded job rows but reported two permanent failures. `retryAttempt` now increments the permanent-failure counter only when exactly one RUNNING/attempt-matched row actually transitions at the attempt ceiling. SQL state guards, retry delays and error redaction are unchanged. Replaced an ineffective unconditional test assertion with real counter/delay checks and added stale/duplicate and retryable-attempt regressions. This repairs retry-callback counter accuracy; it does not claim every terminal job path or production alert delivery is certified.

Complete Java21 default suite: **297 passed**, zero failures/errors/skips (43.697s); `git diff --check` passed. Model-provenance/reuse/V12 CI for d26c48a remains in progress at https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45753590616; inspect its actual XML and HTTP/provider results before changing CTX-4B status. Continue pending CI and the remaining actionable requirement register.


### V12/model-space and guarded metrics accepted — 2026-11-26

`d26c48a295584a52ebe8223ae249f421bc645da6` passed https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45753590616. Downloaded XML: **295 unit + seven PostgreSQL + one actual HTTPS = 303 passed**, zero failures/errors/skips. SharedLibraryImpactPostgresIT has three passed cases, including exact real-provider embedding-call reuse checks, full same-commit embedding-space rebuild and actual HTTP rejection of fingerprint-null legacy vectors. Restricted-role migration executes all twelve migrations; original MCP registration/authentication/impact, generation rollback and separate-JVM recovery assertions pass. Shell boundary tests and actual logical restore preserve all public tables, including new generation provenance metadata. Artifact: `target/ci-d26c48a-reports`.

`7dacc9fb0e26f49e6f65db6127647ad0bc332310` then passed https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45754165076: **297 unit + seven PostgreSQL + one HTTPS = 305 passed**, all zero failure/error/skip counts, with script/restore gates successful. Artifact: `target/ci-7dacc9f-reports`. CTX-4B's implemented, bounded capability is now service-verified under the documented stable-provider prerequisite. This does not certify hot model replacement, every custom embedding provider, pilot performance or overall production readiness. Remaining chunk construction, Maven/Gradle, arbitrary cross-repository propagation, full-application fault/staging and operator gates remain open.


### Actual semantic declaration ownership — 2026-11-26

Real compiled-JAR fixtures reproduced three incorrect attributions: dependency-row traversal order disagreed with the actual JarTypeSolver classpath order; a repository source declaration shadowing a JAR class was tagged as an external dependency; and nested Java declarations used dotted source names instead of their `$` JVM binary names, losing artifact ownership. Pre-fix evidence: `/tmp/ccp-artifact-ownership-before.log` (three failures).

Java method/constructor/reference resolution now retains declaration origin (source, supported JAR declaration, runtime) and the actual JVM binary class name, with this nonsecret evidence persisted in existing call-site evidence. Artifact attribution follows the exact analyzed JAR order and binary entry; source/runtime declarations cannot be guessed as Maven dependencies. The first matching JAR without ownership metadata remains unowned instead of falling through to another artifact. The prior CallSite constructor remains available for Kotlin compiler/internal callers; Kotlin origin enrichment beyond its existing compiler evidence remains separate. Generator 1.12.0 requires standard reindexing. No database migration or change to canonical target signatures, symbol IDs, authentication or tools is involved.

Four new tests use real Java compilation/JARs and actual JavaParser bindings, including a JDK reflection target in the presence of a shadow JAR. Focused resolver/Maven/actual HTTPS suite **19 passed**. Complete Java21 default suite **301 passed**, zero failures/errors/skips (41.514s). Added exact PostgreSQL assertions require persisted JAR-origin Money evidence and two source-origin internal calls with null external artifact; subsequent `mvn test-compile` passed (3.114s). `git diff --check` passed. These additional DB assertions remain IMPLEMENTED_UNVERIFIED until the next exact-SHA CI. This proves attribution for the indexer's effective source/JAR order, not arbitrary runtime classloader order or complete Maven/Gradle reactor semantics.


### Semantic ownership accepted — 2026-11-26

Exact SHA `b2d0b706114411907f6de51c247e9beb52747043` passed https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45755008129. Downloaded reports contain **301 unit + seven PostgreSQL + one HTTPS = 309 passed**, zero failures/errors/skips, plus successful shell/logical restore gates. This includes the new persisted external Money JAR-origin and two internal source-origin assertions, with all previous exact cross-repository impacts, HTTP MCP/security, source reuse, V12 and rollback checks retained. Artifact: `target/ci-b2d0b70-reports`. Java binary/source attribution is service-verified for this scope; complete Maven/Gradle reactor semantics remain open.

### Full application replica consistency fixture — 2026-11-26

`ApplicationReplicaConsistencyPostgresIT` starts **two independent complete Spring application JVMs**, sharing an isolated PostgreSQL schema, Git mirror and real CI Zoekt/Ollama services. It indexes a baseline, pauses the first application's real Zoekt indexer only after the candidate shard is actually indexed, and starts a second application with a competing durable job. Each process has one indexing slot, making the observed busy contender originate from the second replica. Both actual HTTP MCP servers must list exactly six tools, return the previous published file/commit, and exclude an unpublished candidate that is first proven searchable through raw Zoekt. The production 30-second heartbeat must renew the paused job. After releasing the test-only latch, both jobs must succeed with exactly one replacement generation; both servers must read/search the new commit. All embeddings, database writes, Git and Zoekt operations are real; no service responses are mocked.

The latch is a test-source/profile-only subclass that always executes the real indexer before pausing; there is no production hook or changed timeout. Child environments are rebuilt from an allowlist; database credentials are supplied through environment variables, not command lines. Only the fixture's UUID schema, known generation shards, metadata and process logs are cleaned up. Child GC's long initial delay avoids reconciling neighboring fixtures in the shared CI index; the existing mandatory retention/GC gate remains unchanged. Process logs are retained and uploaded even on failure.

Compilation passed, then the complete Java21 default suite **301 passed**, zero failures/errors/skips (45.606s). Workflow YAML and `git diff --check` passed. The new fixture is **IMPLEMENTED_UNVERIFIED** until exact-SHA CI runs it; CI additionally requires exactly one successful/unskipped full-application case. This is application contention/publication/read consistency, **not** full-application crash, network-partition or cross-host/PVC certification. Existing independent lease/publication worker crash recovery remains verified separately. IDX-1/2 stay partial pending broader fault/staging coverage. No production files or migrations changed in this slice.


### Full-application gate polling repair — 2026-11-26

Run https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45756458401 for 5663aeb failed the new application case with **one error, zero failures/skips**. Both real application processes started and registered tools; baseline and replacement indexing reached the post-Zoekt latch. The polling query evaluated `error='repository is already being indexed'` while the new queued job's error was still SQL NULL; Java unboxed the nullable Boolean and threw NullPointerException before contention could be observed. Fixed only this predicate with `coalesce(...,false)`. It still requires the exact QUEUED/attempt-zero/busy-error state. No timeout, publication assertion, service, security or acceptance gate was relaxed. Compilation passed; rerun CI is required. Interrupted-indexer/closed-pool messages in the retained child logs occur during teardown after this primary test error. Logs/reports: `target/ci-5663aeb-reports`.


### Replica search response contract repair — 2026-11-26

Run https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45757589572 for 2e16c9d progressed past real contender acquisition and raw candidate-shard visibility, then failed a new test assertion that expected `search_code.results` to be empty. The actual API returns a per-repository envelope even for no matches: it contained the exact baseline commit, `MatchCount=0` and `Files=null`. Candidate exclusion was already working; the test confused envelope presence with file matches. Corrected it to require the exact repository/commit, zero matches and no files for the candidate query. Positive old/new queries now require actual positive match counts and the exact source filename, including baseline text availability during the publication pause. No production behavior, timeout, security or gate was changed. Compilation passed; service verification remains pending the next exact SHA. Reports and both child logs: `target/ci-2e16c9d-reports`. V13 job-provenance work remains independent and uncommitted.


### Exact job/publication provenance — 2026-11-26

Confirmed two related production defects from actual paths: the manual index endpoint enqueues literal `HEAD`, while the worker indexes synchronized branch HEAD without recording its resolved SHA; and previous-success/provider-generation/retention queries inferred success from any successful job at the same commit. Consequently a successful retry at SHA B could certify earlier failed/unpublished B candidates. Original accepted fixtures enqueued resolved SHAs directly and did not cover this recovery combination.

New forward-only V13 (V1–V12 unchanged) preserves `requested_commit_sha`, adds exact `generation_id` and an explicit unverified-provenance marker. Each owned attempt records its actual synchronized SHA under state/attempt guards. Both real publication and same-commit short-circuit success must atomically associate the exact published generation with matching repository and SHA; stale attempts and unpublished candidates cannot claim success. Job-status HTTP adds audit fields. History lookup, provider lookup and top-two retention protection now require exact successful-generation association. Generator 1.13.0 invalidates older evidence under the existing reindex protocol.

Legacy association is never guessed. Recorded requests are retained, and temporally plausible legacy history is held conservatively by retention while provenance remains unverified. A legacy symbolic ref such as HEAD holds only historical generations created by its recorded completion time; future generations do not accrue that hold. Verified jobs retain their proof marker when later retention clears an expired generation FK. Operators may review and release a legacy retention hold without manufacturing a successful association. Homogeneous-version rollout/rebaselining is required; mixed old/new generator workers are not certified.

Validation: focused job/freshness/impact suite **14 passed**; final full Java21 default suite **303 passed**, zero failures/errors/skips (44.193s). Subsequent acceptance compilation passed (4.418s); workflow YAML and `git diff --check` passed. Added actual PostgreSQL checks for V12→V13 legacy migration, preservation/release of legacy retention holds, matched-attempt rejection of an unpublished same-SHA generation, actual HTTP manual indexing/job-status requested HEAD versus resolved SHA, and successful same-SHA recovery selecting the last genuine published baseline. All original rollback and exact impact assertions remain and execute before recovery. These V13 service/migration assertions are **IMPLEMENTED_UNVERIFIED** until the next exact-SHA CI. The independently repaired full-application gate for 9a08737 is still running; retain its exact outcome separately.


### Full applications accepted; legacy fixture cleanup repair — 2026-11-26

`9a08737ba799add9315744b33238b384cb96d74d` passed https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45758588962. Downloaded XML: **301 unit + eight PostgreSQL + one HTTPS = 310 passed**, zero failures/errors/skips, plus shell and real restore gates. The full-application case passed with two independent JVMs, real services, exact six-tool HTTP registration, actual production heartbeat, real contender rejection, positive baseline file/text visibility during a real candidate shard pause, zero candidate file matches and exact new-commit reads/search after publication. This verifies the stated consistency scope; full application crash/network and cross-host storage remain open. Artifact: `target/ci-9a08737-reports`.

V13 run https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45759170474 at 8eb0b44 had **312 cases, zero failures, one error, zero skips**. All three SharedLibrary cases (including new manual HTTP HEAD audit and same-SHA recovery), full applications, fresh thirteen-migration restricted-role, Graphify, lease recovery and HTTPS passed. The retention case completed its actual V12→V13 legacy-field checks, then its temporary legacy-repository cleanup incorrectly assumed cascading parent deletion. PostgreSQL rejected `DELETE FROM repositories` with constraint `index_jobs_repository_id_fkey`. Corrected only fixture cleanup to delete its exact two jobs, one generation and one repository in child-first order, asserting each count. Existing foreign keys and migrations remain intact. Compilation and `git diff --check` passed. Main retention/legacy-hold checks and overall V13/restore acceptance still require the next green run; no successful production-readiness claim is made from the partial run. Artifact: `target/ci-8eb0b44-reports`.


### Complete application process-death recovery fixture — 2026-11-26

Added a second mandatory `ApplicationReplicaConsistencyPostgresIT` method that kills the actual publisher application JVM after real embedding, PostgreSQL persistence and Zoekt indexing, while its candidate remains unpublished. A surviving complete application must recover the **same durable job**, reach attempt two, publish a new generation distinct from the abandoned candidate, retain the genuine prior baseline and serve the recovered commit through authenticated HTTP MCP read/search/impact calls. The impact response must name exact old/new commits and generation UUIDs and preserve the explicit INCOMPLETE/no-safety-verdict policy for unchanged contracts.

Timing scope is explicit: only this test process profile uses the existing package-scoped three-second/200 ms lease constructor. The original consistency case retains the production thirty-second heartbeat. After actual process death, the fixture backdates only the dead job heartbeat; production polling performs expiry, queueing, retry and publication, and the lease expires naturally. No test directly marks success or publication. Therefore this is full-application kill/recovery evidence with injected heartbeat age, not a measurement of production ten-minute detection or RTO/RPO. No production code, defaults or migrations changed. Network-partition/cross-host staging remain open.

Complete local Java21 default suite **303 passed**, zero failures/errors/skips (47.306s); final acceptance compilation passed (3.467s). Workflow YAML and `git diff --check` passed. The report gate now requires both exact named methods, two passes and zero skip/failure/error nodes; original gates remain intact. Actual crash execution is **IMPLEMENTED_UNVERIFIED** until the next exact-SHA CI. The V13 retention cleanup repair at 8d21409 is independently running in CI 45767629596; record its actual result before claiming complete V13 acceptance.


### V13 and full application process recovery accepted — 2026-11-26

Run https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45767629596 at 8d21409 passed with downloaded XML **303 unit + eight PostgreSQL + one HTTPS = 312 passed**, zero failures/errors/skips, and actual logical restore. This includes completed V13 legacy migration/retention, manual HTTP job audit and same-SHA recovery checks. Run https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45768140338 at 10d5460 then passed **303 unit + nine PostgreSQL + one HTTPS = 313 passed**, all zero failure/error/skip counts. Both named full-application methods executed, including actual publisher JVM death, surviving-app recovery of the same job and exact HTTP MCP baseline/generation checks. Heartbeat-age injection and short test-only lease scope remain as documented; production RTO and network/cross-host staging are not certified. Artifacts: `target/ci-8d21409-reports`, `target/ci-10d5460-reports`. Overall readiness remains NOT READY because other actionable and external requirements remain open.


### Correct indexing failure diagnostic category — 2026-11-26

Actual fixture teardown logs exposed a plain InterruptedException labeled as a database failure. A focused regression reproduced this because the SQL formatter returned class names for every exception chain. It now returns SQL diagnostics only when the chain contains SQLException; other indexing failures log a generic event with the exception class and existing job MDC, without raw non-SQL messages. Actual PostgreSQL SQLSTATE, server message, schema/table/column/constraint, next exceptions and cycle termination remain covered by three new driver-backed formatter tests. Complete local Java21 suite **306 passed**, zero failures/errors/skips (49.150s); `git diff --check` passed. Service CI for this logging-only change remains pending publication. No retry, publication, security, migration or acceptance criteria changed.


### Master directive Phase 1 — complete-input token budgeting (2026-11-26)

Checkpoint c5894be and remote branch verified identical with a clean starting tree. CI 45770009550 succeeded; downloaded `target/ci-c5894be-reports` contains 72 Surefire XML reports, **316 passed, zero failures/errors/skips** (306 default tests, nine PostgreSQL cases, one HTTPS case). This preserves the accepted six-tool MCP, real-service semantic retrieval, publication and separate-JVM recovery baseline.

**Requirement SEM-TOKEN — IMPLEMENTED_UNVERIFIED pending exact-commit service acceptance.** Every structural, document and fallback chunk now passes a complete-input budget after existing character/section/line limits. Estimate is one token per UTF-8 byte plus 32 reserved special tokens; the exact repo/file/class/symbol header consumes the same budget. Cap is min(1500, effective embedding context). This deliberately conservative byte estimate is not an actual model tokenizer count. Oversized metadata fails explicitly; provider truncation remains disabled. Prefer blank lines, then physical line ends; long lines split at code-point boundaries. Carry at most ten whole lines and at most one quarter of the source budget, always advancing. Short inputs retain their original bytes. Generator epoch 1.14.0 forces safe regeneration rather than copying old oversized chunks.

Accepted fixed fallback/config window counts necessarily change when an old window exceeds the new full-input token bound. The existing 121-line and large-config fixtures remain unchanged. Acceptance now checks every fallback line against its exact source slice, all 121 lines covered, maximum sixty-line ranges, section containment, exact configuration reconstruction and full persisted UTF-8 input bounds. Small Markdown and inline Java source assertions remain exact and unchanged. Existing impact, security, provenance, reuse and rollback assertions remain intact. Real Ollama/PostgreSQL/MCP verification will run in the mandatory workflow; helper tests alone do not close the feature.

Phase 1 tiny merging and structural-language coverage remain PARTIALLY_IMPLEMENTED / NOT_IMPLEMENTED as previously inventoried; automated onboarding, reactor/Gradle, general cross-repository chains and later acceptance phases remain open. Overall **NOT READY FOR PRODUCTION**. No migration or reference-repository change.

Local Java 21 full suite: **311 passed, zero failures/errors/skips**, 72s (`/tmp/ccp-token-full.log`). Added final long-configuration reconstruction regression then ran the focused input-budget suite: **six passed**, zero failures/errors/skips (`/tmp/ccp-token-final.log`); all acceptance source compiles. `git diff --check` passed. PostgreSQL/Ollama execution is not claimed locally (no running Docker daemon).

### Master directive Phase 1 — adjacent tiny Java declarations (2026-11-26)

**SEM-TINY — IMPLEMENTED_UNVERIFIED for Java, broader language acceptance remains open.** Source slices now expose exact UTF-16 offsets as well as physical lines. Retrieval planning merges adjacent declarations when either neighbour is under five lines, only within the same named owner, only across whitespace and within the character cap. Constructors, getters/setters, beginning/end small methods, inline overloads, documented methods and CRLF preserve exact original substrings. Intervening fields/classes block merging. Groups enumerate all member signatures; no member is silently attributed to another method. Original graph declarations, their names and ranges remain separate. Group inputs still pass the complete metadata/token budget. Epoch 1.15.0 prevents obsolete chunks from being copied unchanged.

Five parser-backed group tests and six existing raw-source tests plus six input-budget tests: **17 passed**, zero failures/errors/skips. Complete local Java21 regression suite: **317 passed**, zero failures/errors/skips, 44.451s (`/tmp/ccp-tiny-full.log`). Acceptance compilation and `git diff --check` passed. PostgreSQL acceptance explicitly requires one merged Money overload chunk containing both exact source definitions at lines3–4 and two independent METHOD graph nodes at lines3 and4; the existing semantic call-site target, version, impact, MCP and rollback assertions remain intact. The original single-declaration source-slice regression remains unchanged. Service execution is pending exact-SHA CI; retrieval-quality and remaining language matrix are not claimed complete.

Token-budget predecessor ded3908 is pushed and CI 45773939855 is running. Next: inspect actual reports, extend structural planning to supported non-Java languages with authoritative grammar evidence and real-provider fixtures; do not start onboarding before completing the semantic phase's independently actionable implementation.

### Token-stage source-range repair from actual CI

Run 45773939855 (ded3908) executed the real service suite but failed the unchanged Markdown assertion: expected 1:3, actual 1:2. An unchanged section's intentional trailing blank line was incorrectly recounted using String.lines(). Added an explicit upstream end-line overload; the indexing pipeline now preserves original range coordinates when no token subdivision occurs. The exact original Markdown assertion is retained; a focused section-through-budget regression reproduces and fixes it. Seven budget tests passed, zero failures/errors/skips. Native structural coverage work is separate and uncommitted: java-tree-sitter1.12 bundles an x86_64-only macOS dylib, incompatible with the local ARM JVM; mandatory native fixtures exposed this concrete environment limitation. No structural readiness claim or skip added.

### Master directive Phase 1 — native structural retrieval (2026-11-26)

**SEM-STRUCTURE — PARTIALLY_IMPLEMENTED**, not full advertised-language closure. Added complete Tree-sitter definition/header source ranges for Kotlin, Python, JavaScript, TypeScript/TSX, Go, Rust, C/C++, C# and Ruby. Exact original character slices, names and all non-whitespace source coverage pass thirteen native cases. Unknown/error syntax or unavailable native library falls back; class scopes are retained for tiny grouping. Closed per-file parsers have a two-second timeout and bounded traversal. Physical line-start lookup avoids quadratic prefix rescanning. Existing Java parsing is preserved. Generator1.16.0 invalidates prior output safely. Pinned Graphify0.9.118 wheel dispatch inspected with verified SHA-256; complete coverage distinctions are in IMPLEMENTATION_PROGRESS.md (56 extractor families includes non-code, not 56 semantic languages).

Enabling the actual JNI library exposed two prerequisites in the existing contract source parser: missing explicit LibraryLoader.load() and treating JNI's normalized UTF-16 indices as UTF-8 bytes. Corrected initialization, direct String slicing and shared-parser serialization; parser version1.2.0. A mandatory native Kotlin Unicode definition test and the existing overload/range test pass. No tests skip when native parsing is unavailable; use the compatible native test runtime described in the progress document. ARM JVM cannot load the bundled Intel macOS dylib, an actual local architecture limitation, not a claimed production pass.

Native Java21 focused tests **27 passed**, zero failures/errors/skips. Complete Java21 Intel/Rosetta default suite **332 passed**, zero failures/errors/skips, 2m19s (`/tmp/ccp-structural-full.log`). Sources and acceptance tests compile with local ARM Java21; compatible Intel21 executes actual native assertions. Added real PostgreSQL Python method range/content checks, independently labelled natural-language refund retrieval over authenticated HTTP MCP and actual pinned Graphify Python extraction assertion. Those service additions are **IMPLEMENTED_UNVERIFIED** until exact-SHA CI.

Run45775591260 at a7ebd2f confirms all three SharedLibrary acceptance methods passed (including unchanged exact Markdown ranges, merged overloads, token bounds, real semantic retrieval, exact impact and rollback). Overall CI failed a separate full-app consistency check: its unpublished Zoekt shard was not observable before the strict20s query deadline. Source/evidence identify a concrete isolation defect capable of deleting these shards: the SharedLibrary Spring test context stayed cached (no shutdown before replica fixtures); its production60s orphan cleanup examined the same Zoekt directory while the replicas used independent PostgreSQL schemas. Closed the completed SharedLibrary context with AFTER_CLASS DirtiesContext, matching Graphify test lifecycle. This removes a foreign-catalog background cleaner; no production timeout, GC policy, replica assertion or safety gate changed. Actual re-execution remains mandatory; no green overall release claim yet. Downloaded reports: target/ci-a7ebd2f-reports.

Final native parser safeguards (two-second parse timeout, depth256 traversal guard, malformed-tree rejection) and header identity checks passed the same **27 focused cases**, zero failures/errors/skips (`/tmp/ccp-native-guards.log`); final acceptance compilation and `git diff --check` passed. The full332 result above precedes these final guards; service and complete final CI remain pending.

### Portable native grammar runtime and additional source families — 2026-11-26

CI45777394051 at6b11b2e failed the new mandatory native cases before service acceptance: the former seart1.12 .so links `libc.musl-x86_64.so.1`, unavailable on the glibc Ubuntu runner / Noble application image. Its macOS library is Intel-only. The earlier Mac Intel332 result was valid for that environment, not Linux portability. Extracted actual ELF dependency strings established the mismatch; strict tests were retained, not skipped.

Replaced the incompatible dependency with `io.github.bonede:tree-sitter:0.26.6` and individually pinned grammar artifacts (exact versions in pom.xml). These are independent standard third-party dependencies, no reference-product coupling. The GNU core binary's required GLIBC symbols go no higher than2.14; actual runner loading must still pass CI. ARM macOS native loading and every grammar fixture pass directly on the usual Java21 runtime. The NativeSyntax adapter preserves normalized Java character ranges with explicit UTF-16LE input, closes native parsers/trees, enforces deadline/cancellation through the provider's native progress callback and reader, preserves interrupted status and resets aborted parsers. Actual native deadline/reuse and interruption tests pass. Existing contract parsing uses the same adapter and preserves its source/range assertions.

Added Scala/PHP/Swift/Lua/Bash and pinned-extractor aliases for JS/TS/C++/Ruby. Lua's `function_definition_statement` selector is established from the actual valid grammar tree. All eighteen structural tests retain exact symbol identity, source slicing and every non-whitespace character; no fixture or assertion is skipped. Generator1.17.0 forces regeneration. Supported-family/optional/fallback distinctions remain in IMPLEMENTATION_PROGRESS.md; this does not close all original language or retrieval-quality requirements.

Java21 ARM focused: **22 passed**, zero failures/errors/skips (`/tmp/ccp-portable-focused.log`). Complete Java21 ARM suite: **339 passed**, zero failures/errors/skips,45.720s (`/tmp/ccp-portable-full.log`). `git diff --check` passed. No local PostgreSQL/Ollama acceptance claimed. Mandatory next exact-SHA CI must verify native Linux loading, real Python structural persistence/MCP retrieval, Graphify, context lifecycle isolation and all prior security/impact/rollback/full-app assertions. Overall NOT READY FOR PRODUCTION; subsequent implementation phases remain open.

Portable runtime CI45779018045 (d9b469c) executed339 unit cases: **338 passed, one Lua structural fixture failed, zero errors/skips**. Core GNU JNI, mandatory Kotlin Unicode, cancellation and every other grammar passed on Linux. The same Lua fixture passed on ARM macOS. Therefore full portability is not yet verified. Added failure-only test diagnostics that independently load the failing grammar and report bounded AST node types/offsets and parser error state; native loader failures propagate their actual exception. No raw source, secrets, skip or changed expected name/range. Next CI must establish the platform-specific cause before any Lua-ready claim.

### Canonical parser input and integrated semantic acceptance gate — 2026-11-26

Run45779507700 (3f0b5ea) supplied the actual Linux Lua AST: the GNU library loaded, but valid fixture source became an ERROR tree under the adapter's UTF-16 input. Other native fixtures passed. Changed adapter input to standard UTF-8 and retained exact Java character coordinates via a precomputed byte-to-character map; ASCII uses an allocation-free identity map. Deadline, interruption, parser reset and tree lifetime controls are unchanged. Failure-only diagnostics now also expose the binding's direct UTF-8 parse tree if Lua still fails. This is pending actual Linux verification; a local pass is not evidence that the platform-specific failure is closed.

Added a second mandatory GraphifyPostgresIT case using the complete production indexing pipeline with Graphify enabled, actual Ollama, PostgreSQL/pgvector and authenticated Streamable HTTP MCP in one scenario. Real Java/Kotlin/Python/TypeScript source must have Graphify records, native METHOD declarations and actual method chunks (class headers/fallback alone cannot pass). It checks exact tiny Java group lines4–8, every line9–111 of a large Unicode method, full-input byte budgets, all hashes/vectors, exact model fingerprint and job/generation/repository/commit provenance. A natural-language cancellation/refund question must retrieve the labelled implementation through HTTP MCP. Editing one tiny member must call real embed(String) exactly once and preserve every other vector; deleting Python must remove its graph/chunks and eliminate it from search through the same MCP session. Existing direct Graphify node/edge case remains mandatory. The workflow now requires both exact method names, two passes and zero failure/error/skip nodes; ten PostgreSQL cases plus separate HTTPS remain required. No service, previous assertion or gate bypassed.

Local ARM Java21 default suite **339 passed**, zero failures/errors/skips,56.107s (`/tmp/ccp-semantic-e2e-full.log`). Final added provenance/range checks compile. Ruby workflow YAML parse and `git diff --check` passed. New real-service case is **IMPLEMENTED_UNVERIFIED** until exact-SHA CI; no local Docker/service acceptance or full Phase1/PRD readiness claim. Subsequent deployment/operational/other capability phases remain open.


### Upstream Lua grammar repair and real local acceptance — 2026-11-26

**Confirmed cause:** the published bonede Lua2.1.3a ABI13 GNU binary rejects unchanged valid Lua under the binding's direct UTF-8 parser, independent of our adapter. Reproduced locally on GNU Linux; the same artifact accepts it on Mac. Three released parser-core versions (0.25.3,0.26.3,0.26.3.1) reproduce the GNU failure. Canonical UTF-8 alone did not fix it. Upstream Lua v0.4.1 ABI15 parses the same fixture correctly in both environments.

Removed that defective Maven grammar artifact. Packaged pure grammar libraries from exact upstream commit816840c592ab973500ae9750763c707b447e7fef, source SHA256 a73791322252c6917aee75bd371290c0cc748a04450ea57a161c8773bba0520a, with the complete MIT license and source attribution. The maintainer script checks source hash before compiling only trusted upstream C, rebuilds four Mac/GNU architectures, and emits SHA256SUMS. Its full rebuild procedure was executed successfully, not only syntax checked. Normal builds/application startup need no compiler or network download. BundledLuaGrammar bounds resource size, verifies the selected binary's SHA256, uses a private temporary directory/read-only library file and the standard language-load API. Mac install names are portable @rpath names, with no workstation output paths. Generator1.18.0 safely invalidates previous chunks.

**Actual validation:** full local ARM Java21 default suite339 passed, zero failures/errors/skips (50.642s, /tmp/ccp-upstream-lua-full.log). Final native matrix22 passed on Mac ARM and Intel, GNU ARM and GNU x86; GNU x86 runs under local Docker emulation, not a throughput claim. Logs: target/native-junit-arm64.log, target/native-junit-amd64.log, target/native-junit-macos-x86_64-final.log and /tmp/ccp-final-native-bundle.log. All cases discovered and executed; none aborted/skipped. Source-script syntax and git diff checks passed.

Docker Desktop was started successfully. Isolated loopback-only PostgreSQL17+pgvector, pinned Zoekt image and Ollama0.13.3 with both pinned model names now support real local acceptance. The integrated Graphify suite passed **2/2**, zero failures/errors/skips (83.60s initial run;97.26s in the full suite). It executed actual Graphify0.9.118, model embeddings, structural method/source bounds, exact tiny grouping, hashes/model provenance, authenticated HTTP semantic retrieval, one-input re-embedding and deleted-vector exclusion. This is functional fixture evidence, not representative scale or overall production certification.

The first complete local profile ran11 cases:9 passed,2 failed. Both full-application failures were traced to the untracked local Docker indexer wrapper rejecting exact JUnit temporary mirror paths outside the project target directory (exit2, native Git objects valid). The wrapper now permits only those controlled mirror roots and mounts only the selected source read-only; production code/assertions/timeouts are unchanged. A complete rerun is in progress in target/local-complete-postgres-final.log. No claim that the full profile or new CI passed until its actual reports are inspected. Local model/provider resources remain owned test fixtures, not a production deployment.

### Deterministic acceptance snapshots and complete local acceptance — 2026-11-26

The previous full/incremental snapshot failure contained the same36 records; nested Kotlin invocations sharing source line and caller were returned in different physical order. Appended invocation,resolution_status,resolved_signature to the existing semantic_call_sites snapshot ORDER BY. No rows, values, joins, filters, classifications or assertions changed. Fixture purge now waits for repository ownership, fences the purge and uses the existing durable cleanup outbox instead of racing post-publication/global Zoekt cleanup; every fixture generation must have QUEUED/DONE cleanup ownership and the repository must be absent.

Complete local Java21 real-service acceptance **11 passed, zero failures/errors/skips** (`target/local-acceptance-ordering-final.log`): restricted-role1, retention1, Graphify2, complete application consistency/recovery2, SharedLibrary3, HTTPS Maven1 and separate-JVM lease1. The SharedLibrary scenarios executed authenticated HTTP MCP impact, exact provider/consumer/version/symbol assertions, full-vs-incremental equivalence, model-space rebuilds and rollback. Both application JVM recovery assertions executed. No acceptance criteria or existing indexing deadlines were relaxed. Full default339 and final four-platform native22 evidence remain as recorded above. Workflow YAML, maintainer script syntax and git diff checks passed. The next exact-SHA CI still must pass before treating this checkpoint as CI-accepted. Overall production-readiness work remains incomplete.


### Revised master directive and automated onboarding — 2026-11-26

Source: user-supplied `1e1539ed-e42a-4e4d-a786-25b4660bd0e7/Pasted text.txt`, original PDF pp.3/9, later lifecycle/security requirements. This supersedes the earlier phase order. No new audit cycle or accepted-baseline rerun is required: downloaded exact-SHA c9fbb1a XML confirms350 passes, zero failures/errors/skips. Actual full-application process-death recovery, separate-JVM fencing and logical restore are accepted scoped capabilities; production network partitions, WAL/PITR and whole-environment recovery remain open.

| ID / source class | Expected behavior / implementation | Status / remaining acceptance | Release classification |
|---|---|---|---|
| LIFE-AUTO / original PRD | One admin registration verifies read-only Git access/default branch and atomically schedules an initial durable job (`RepositoryController`, `RepositoryOnboarding`, V14) | PARTIALLY_IMPLEMENTED: HTTP/PG concurrent duplicates, automatic all-four-context indexing and rejection/status checks passed locally; configuration discovery and live provider acceptance remain open | Mandatory technical |
| LIFE-WEBHOOK / original + subsequent | Separate management credential; bounded provider enumeration, crash-idempotent create/update, durable claim/retry and status (`GitHubWebhookClient`, `RepositoryOnboarding`) | PARTIALLY_IMPLEMENTED: repository-hook adapter has controlled-provider/real-PG claim-recovery coverage; GitHub App central installation/configuration integration, deletion and missed-event reconciliation remain open. Live GitHub approval/isolated test repository unavailable; no live provider mutation attempted | Mandatory technical + external provider acceptance |
| LIFE-UPDATE / subsequent | Stable identity across rename, URL/branch/team/config changes | PARTIALLY_IMPLEMENTED: disable/purge/reactivation retained; complete update API remains open | Mandatory technical |
| IDX-INCREMENTAL / original | Changed-file extraction and clean-rebuild equivalence across all contexts | PARTIALLY_IMPLEMENTED: vector reuse accepted; Graphify fresh-snapshot full extraction still open | Mandatory technical |
| SEC-EXECUTION / production hardening | Enforced filesystem/network/resource isolation before untrusted build execution | PARTIALLY_IMPLEMENTED: application guards only; no new build-script execution added by onboarding. OS boundary remains mandatory before widening compiler/build execution | Mandatory technical |
| OPS-ACCEPTANCE / production hardening | Real deployment/network/WAL-PITR, scale and quality gates | BLOCKED for representative deployment/organization evidence; independently implementable harness work remains actionable | Mandatory technical + operator environment |
| CLIENT-ACCEPTANCE / original | Real advertised agent workflows | IMPLEMENTED_UNVERIFIED: HTTP protocol gates accepted, real clients not certified | External client acceptance |
| ORG-SSO / original post-pilot | Company SSO after pilot | NOT_APPLICABLE_WITH_JUSTIFICATION for pilot gate; remains post-pilot roadmap | Organizational / post-pilot |
| SCIP / architectural enhancement | Evidence-based comparison, adopt only on measured benefit | NOT_IMPLEMENTED evaluation; not a replacement for original features | Approved evaluation; adoption optional |

Testing/push/CI evidence for new onboarding must be appended after actual execution. Overall NOT READY FOR PRODUCTION. No migration history rewritten; V14 is forward-only. No reference repository changes.


Local onboarding evidence: Java21 full default suite345 passed before final HTTP rejection/helper refinements; final21 focused cases passed (Graphify2 + SharedLibrary3 + durable onboardingPG1 + webhook/Git/lifecycle units15), all zero failure/error/skip. Full real-service profile12 passed, including unchanged whole-application recovery2, separate-JVM lease1, retention1, restricted-role migration1, HTTPS Maven1 and the new onboardingPG1. Final all-four-context automatic onboarding and403/400/409/404 assertions passed through HTTP with the production security configuration; no manual indexing/poll is used to establish initial publication. Logs: `target/onboarding-unit.log`, `target/onboarding-acceptance.log`, `target/onboarding-final-focused.log`. Final default-suite rerun also passed345/345 with no failures/errors/skips (`target/onboarding-unit-final.log`). Exact-SHA CI remains pending until recorded. Live GitHub management/App credentials, reachable callback and isolated approved provider fixture are not configured locally; no external repository or hook was mutated. Only the owned local fixture services were used. Replica storage, OS isolation, live provider delivery and all later directive phases remain open.


### Automatic onboarding accepted; central App authorization under implementation

Accepted commit35ef2b516262d961fe1951efdf3bec106d756834, CI https://github.com/WynkLimited/Code-Context-Platform/actions/runs/45851325380. Downloaded actual XML in `target/ci-35ef2b5-reports`:345 unit +12 integration =357 passed, zero failures/errors/skips. Shell, real logical restore and all named existing/new report gates succeeded. This accepts single-request automatic initial indexing, all-four-context Graphify/Ollama/Zoekt/PG/MCP fixture, concurrent duplicate requests, rejection403/400/409/404, durable registration rollback and controlled-provider lost-response/claim recovery. Live GitHub management is not certified.

Next slice (uncommitted): `GitHubAppIntegration` signs bounded RS256 JWTs from an operator-mounted RSA PKCS8 key, rejects source-controlled/symlinked source keys, requests repository-scoped read-only installation credentials and validates the returned permissions and actual single-repository listing. Tokens stay in memory for at most5minutes; no developer credential or repository-content write permission is borrowed. App mode verifies installation/push subscription and the existing central HTTPS/JSON/TLS webhook configuration, without per-repository hook writes. Public GitHub and same-host Enterprise API mappings are explicit, preventing credential submission to the wrong provider. Malformed/incomplete App key configuration fails startup; no unsafe broad-token fallback occurs when App mode is enabled.

Forward V15 records integration mode/configuration and genuine HMAC signing-key fingerprints. A masked provider secret is never called verified: API status separates configuration confirmation from fresh signed delivery proof. Central ingress accepts provider casing without changing registered identifiers; ping does not enqueue work. Controlled signed HTTP/replay/provenance acceptance is being added, not labelled live GitHub. A durable, idempotent HEAD catch-up job after hook establishment closes the initial pre-registration push window. General missed-event polling and lifecycle/App-installation-revocation processing remain open.

Three new cryptographic/provider-fixture tests plus existing focused regressions passed17/17 before the final provenance/ping/signed-HTTP additions. Current full real-service12-case run is ongoing; final unit/focused/CI evidence must be appended after execution. No actual App/private-key/provider credentials or public callback are configured in this environment. No external hooks or other repositories were modified. Lifecycle updates, genuine incremental Graphify, execution isolation, reactors/Gradle, general propagation and every subsequent mandatory phase remain actionable/open; overall NOT READY FOR PRODUCTION.


Final local App evidence: full Java21 default suite349 passed (`target/github-app-unit-final.log`) before the one additional production-credential guard fixture; final focused23 passed (`target/github-app-final-focused.log`) including that guard, real signed HTTP push/replay/key fingerprint and unchanged exact MCP impact assertions. Seven final targeted cases passed (`target/github-app-rotation.log`), including real PostgreSQL preservation of valid delivery proof across unchanged reconciliation and invalidation after key rotation, plus crypto/provider/config tests. The full real-service profile12 passed (`target/github-app-acceptance.log`) with V15 and all prior Graphify/recovery/retention/HTTPS gates. All counts have zero failures/errors/skips. Exact-SHA CI is pending; expected final discovery is350 unit +12 integration =362 cases. No live-provider or production readiness claim. Source/code review, YAML parsing and `git diff --check` passed. Next actionable phase remains stable-identity lifecycle updates, followed by genuine incremental extraction and enforced isolation.


### User-requested lifecycle implementation checkpoint — 2026-11-26

Accepted predecessor: f19905b351a0c2fde28aa5f05955b63b687e54ba, CI45855613211. Downloaded actual362 cases (350unit+12integration), zero failures/errors/skips, all restore/script/report gates successful (`target/ci-f19905b-reports`).

Current lifecycle implementation introduces stable repository UUIDs across configuration updates, application/database configuration-revision fencing, explicit desired-enabled state, durable old-mirror preparation, owned-hook retirement, path reservation and owner-team administration/status/retry. Old configuration generations are excluded from the new compatibility baseline. `find_symbol` filters disabled repositories. Provider repository IDs and callback provenance guard retirement; central App callbacks are not deleted.

Status: IMPLEMENTED_UNVERIFIED for new lifecycle paths; not production-ready. Current local checks:351 unit/regression cases passed, zero failures/errors/skips (`target/lifecycle-unit-checkpoint.log`); restricted-role V1–V16 migrations and durable onboarding PostgreSQL fixtures2/2 passed (`target/lifecycle-postgres-checkpoint.log`). YAML parsing and whitespace checks passed. V16 has now executed in isolated local PostgreSQL schemas: never rewrite it; use forward migrations.

Outstanding before lifecycle closure: actual PATCH→worker→HTTP MCP rename/URL/branch/team-transfer/reactivation acceptance; stale revision rejection with a valid old lease; disable/purge during preparation; path reuse/conflicting updates; provider retirement recovery; provider-call/configuration concurrency and identity drift; configuration discovery; missed-event reconciliation; App installation revocation. These remain actionable development, separately from externally blocked live GitHub certification. No build-script execution, reference-repository changes or production deployment occurred.

An earlier checkpoint commit/push command was not executed: automatic approval review failed because of a usage limit, explicitly not an unsafe-action determination. The user subsequently requested retrying publication. Record actual remote equality and exact-SHA CI after a successful push. Overall NOT READY FOR PRODUCTION; continue implementation after publication.


### Lifecycle checkpoint accepted; end-to-end lifecycle acceptance added — 2026-11-26

Checkpoint84a63d9ef2fda51bf6a6a2edbe3c20be7d2f7da4 was pushed to the existing branch and passed CI45861836589. Downloaded XML in `target/ci-84a63d9-reports` contains363 cases, zero failures/errors/skips. This accepts the checkpoint's existing gates, not the subsequent new lifecycle scenarios.

The resumed slice adds real PostgreSQL lifecycle fencing/owned-mirror acceptance and actual HTTP MCP lifecycle acceptance. Both passed individually: `target/lifecycle-postgres-new.log` and `target/lifecycle-http-mcp.log`. The latter exercises rename, alternate Git URL, branch change, ownership transfer, exact new commit/source/symbol visibility, rejection of stale publication with a still-valid old lease (SQLSTATE23514), disable during preparation, and reactivation of the same UUID. Existing Java/Kotlin/REST impact scenarios are unchanged. CI now requires all four exact shared-impact method names and the new exact PostgreSQL lifecycle method; no skips are accepted.

The HTTP test exposed a real tool schema mismatch: `read_file` accepted nullable line bounds in Java but marked them required in generated MCP schema. Explicit optional `@ToolParam` metadata now matches the existing behavior; authorization/path/response bounds remain unchanged. Lifecycle status exposes enabled state and the actual tracked index job, and asynchronous PATCH returns202. Malformed opaque HTTPS identities are rejected without a null-path exception.

Java21 full unit suite351 passed, zero failures/errors/skips (`target/lifecycle-unit-acceptance.log`). Full14-case Java21/PG17 real-service acceptance passed, zero failures/errors/skips (`target/lifecycle-full-acceptance.log`), including all four HTTP MCP shared-impact cases and real Graphify, replica/crash recovery, retention, HTTPS Maven, onboarding and lifecycle fixtures. Workflow YAML parsing and `git diff --check` passed. Exact-SHA CI for this new slice remains pending. No live GitHub certification, deployment or reference-repository modification. Remaining actionable lifecycle gaps include provider/configuration concurrency and identity drift, case-alias namespace contention, configuration discovery, periodic missed-event reconciliation and installation revocation; overall NOT READY FOR PRODUCTION.


### Provider retirement diagnostics — resumed after lifecycle publication

Lifecycle acceptance slice13f0824bcf314d36d4cf9693cf9aa90648a740ef was pushed with local351 unit and14 real-service integration cases passing. Its pull-request workflow is45864999473; duplicate manually dispatched45865007993 was cancelled to avoid redundant CI work.

A narrow resumed correction distinguishes immutable provider-repository ID changes from genuine HTTP redirects. Previously a successful provider lookup returning a different ID fabricated `ProviderFailure(301)`. The client now raises `ProviderIdentityChanged`, while lifecycle retirement retains the same validated-new-namespace fallback and refuses to inspect/delete hooks under a reassigned namespace. The regression verifies that only the repository GET occurs for an ID mismatch; existing callback,404/permission-denial and deletion checks remain intact. Focused Java21 tests8/8 passed (`target/provider-retirement-diagnostics.log`). Full Java21 unit suite351 passed, zero failures/errors/skips (`target/provider-retirement-unit.log`); complete diff review and `git diff --check` passed. Exact-SHA CI remains pending; this is not live-provider certification or closure of the remaining lifecycle gaps.


### Case-alias namespace and mirror reservations — 2026-11-26

Registration and lifecycle updates now serialize on the same database case-folded namespace advisory key, then reject another UUID registered under a case alias (including disabled rows). Responses and persisted repository names retain their exact registered spelling. Pending old-mirror reservations and cleanup ownership checks compare case-folded paths conservatively, preventing an alias from reclaiming an in-flight cleanup path on case-insensitive filesystems. Existing legacy aliases are not silently merged; operators must reconcile pre-existing ambiguity.

The existing real PostgreSQL lifecycle fixture verifies alias rejection, the owning UUID exemption and pending old-path reservation. The existing HTTP MCP lifecycle fixture verifies that an alias registration returns409 while the original UUID, spelling, transitions and authenticated source/symbol assertions remain intact. Both passed (`target/lifecycle-case-alias.log`:2 passed, zero failures/errors/skips). Full Java21 unit suite351 passed, zero failures/errors/skips (`target/lifecycle-case-alias-unit.log`); complete diff review and `git diff --check` passed. Exact-SHA CI remains pending. No schema/migration, canonical impact identifier, provider credentials, or reference repository changes.


### Provider reconciliation/configuration serialization — 2026-11-26

Resumed after pushing0cd73bd. Reconciliation now holds a shared lock on the enabled repository configuration from its single-snapshot read through bounded provider calls and persisted hook provenance/catch-up enqueue. Lifecycle mutations must acquire the conflicting repository write lock before changing metadata or capturing old-hook provenance. The lease row is fenced only after provider calls, allowing its independent heartbeat to renew during HTTP. Stale claim tokens are checked before any provider mutation. Error status still persists only the underlying exception category.

Real PostgreSQL controlled-provider acceptance passed (`target/provider-configuration-concurrency.log`:1 passed, no failures/errors/skips). While the provider exchange is paused, an actual competing configuration UPDATE times out with PostgreSQL SQLSTATE55P03 and rolls back; after provider completion the hook is READY, the revision remains unchanged, and existing lost-response recovery, claim fencing, unchanged signing-proof preservation, rotation and retry assertions pass. This verifies database serialization, not a live GitHub deployment or recovery of every possible remote-success/database-failure saga. Full Java21 unit suite351 passed, zero failures/errors/skips (`target/provider-configuration-unit.log`); complete diff review and `git diff --check` passed. Exact-SHA CI remains pending. Remaining lifecycle work includes immutable-provider drift policy, configuration discovery, general missed-event polling and installation revocation. Overall NOT READY FOR PRODUCTION.


### Accepted lifecycle baseline and immutable provider binding — 2026-11-26

All prior scoped runs passed: ea9f7ae/45865384559, 0cd73bd/45865793906 and657f21a/45866274097. The latest downloaded XML (`target/ci-657f21a-reports`) verifies365 cases (351 unit +14 integration), zero failures/errors/skips, and all named PostgreSQL/HTTP MCP/recovery/Graphify/HTTPS Maven/lifecycle gates plus shell and logical restore checks passed (`target/ci-657f21a-steps.tsv`). This supersedes earlier pending-CI entries for those commits; it does not certify broader PRD completion.

The resumed implementation binds subsequent repository-hook and central-App reconciliation to the already-confirmed provider repository ID. A reused namespace fails visibly before hook enumeration/mutation; its old provider ID and verification provenance remain intact. Repeated retries do not grant permission to adopt another provider identity. An explicit authorized clone-URL change atomically saves old-hook retirement provenance and invalidates the current binding for the new URL; branch, team, credential and callback changes do not discard that binding. Retirement can call a hook reused only when the provider ID also matches. No new migration is needed because V16 already stores both current and retirement provider IDs.

Seven focused tests passed with real PostgreSQL and controlled-provider exchanges (`target/provider-identity-binding.log`), including no POST/PATCH on identity drift, retained proof, and relocation provenance. Full Java21 unit suite351 passed with zero failures/errors/skips (`target/provider-identity-unit.log`); complete diff review and `git diff --check` passed. Exact-SHA CI remains pending. Live GitHub delivery, configuration discovery, general missed-event polling, installation revocation and subsequent mandatory directive phases remain open. Overall NOT READY FOR PRODUCTION.


### Durable missed-push recovery and identity-drift suspension — 2026-11-26

Forward V17 adds due/scheduled/job audit fields and an enabled-repository due index. `RepositoryRefresh` atomically selects a due row with SKIP LOCKED, enqueues HEAD via the existing production indexing method and advances its schedule. Active jobs, lifecycle preparation and disabled repositories coalesce/defer checks; the poll has a10-repository batch bound. Onboarding status exposes the actual latest refresh state/error. No extractor, security or publication bypass was added.

A detected provider identity mismatch now atomically soft-disables the repository while retaining old-hook proof and failure evidence. Lifecycle transitions clear old claim tokens, fencing a late failed provider attempt from a newly authorized configuration. Existing provider retry/claim/lost-response and signing-proof assertions remain intact.

Four targeted real-service cases passed (`target/missed-event-recovery.log`): V1–V17 under a non-superuser, PostgreSQL refresh enqueue/schedule rollback, competing-replica coalescing, active-job/lifecycle/disable deferral, provider drift suspension, and actual scheduled worker→HTTP MCP recovery to the exact new commit/source with no webhook/manual indexing call. The existing lifecycle and former-owner rejection assertions remain unchanged. V17 has executed locally: never rewrite it. Full unit/full integration/CI results are recorded after execution. Configuration discovery, App revocation and subsequent directive phases remain open; overall NOT READY FOR PRODUCTION.


Final missed-event local validation:351 Java21 unit cases and15 real-service integration cases passed, zero failures/errors/skips (`target/missed-event-unit.log`, `target/missed-event-full-acceptance.log`). The final full run also verifies that a second unchanged scheduled HEAD check reuses the exact published generation and that lifecycle transition clears the previous provider claim. YAML parsing, inline Python gate compilation/execution against the real local XML, complete diff review and `git diff --check` passed. Prior provider-binding commit b6f5a65 is accepted by CI45873560029: downloaded365 cases, zero failures/errors/skips (`target/ci-b6f5a65-reports`). New missed-event slice exact-SHA CI is pending; expected366 cases (351unit+15integration). No live-provider, latency, production-capacity or overall completion claim.


### GitHub App access revocation and replica credential invalidation — 2026-11-27

Forward V18 records confirmed installation/host binding, common delivery receipts surviving repository purge, and row-serialized installation epochs. Epoch checks invalidate cached App credentials across instances; a revocation committed during provider issuance prevents caching the credential. Signed installation deletion/suspension and repository-removal events use persisted provider identities to suspend access, cancel queued jobs and fence publication. Restoration events never automatically grant platform authorization. Unknown legacy installation provenance and empty removal lists are handled conservatively; no invented provider binding or global hook deletion occurs.

Local evidence so far:14 focused unit cases passed (`target/app-revocation-focused-final.log`); restricted-role V1–V18 and actual PostgreSQL revocation/cache acceptance2 passed (`target/app-access-postgres.log`); signed HTTP/MCP + existing webhook/PG acceptance8 passed after the protocol-status correction (`target/app-revocation-http-final.log`). Final HTTP/PG fault acceptance2 passed (`target/app-revocation-final-faults.log`), including controlled database failure503 with no receipt/access change, no private SQL error in the response, invalid HMAC401, changed redelivery409, exact previous-generation publication rejection23514 under a valid old lease, former/current-owner MCP read denial, different-installation preservation and no automatic restoration on unsuspend. The PostgreSQL fixture also proves transaction rollback, unchanged receipt/epoch on failure, legacy-push and cross-event collision rejection, receipt preservation after scoped-history removal, independent replica cache invalidation and legacy binding suspension.

A real HTTP test initially failed409→401 because a controlled ResponseStatusException redispatched through API-key-protected `/error`. A controller-scoped response handler now preserves controlled protocol statuses directly; database errors return sanitized503 and log category/SQLSTATE only. SecurityConfig, API-key/async handling, CSRF, origin validation and tool registration were not changed. The old unit transaction stub was replaced with a Spring transaction-aware fixture; all existing webhook assertions remain intact.

V18 has executed locally: never rewrite it. Full unit/full16-case integration and exact-SHA CI are pending. Configuration discovery and subsequent mandatory PRD phases remain actionable; live-provider/staging/client/benchmark certification still requires genuine external evidence. Overall NOT READY FOR PRODUCTION.


Final App local evidence: full Java21 unit suite351 passed (`target/app-revocation-unit.log`), full real PostgreSQL17/Graphify/Ollama/Zoekt/HTTP MCP integration profile16 passed (`target/app-revocation-full-acceptance.log`), zero failures/errors/skips. All existing exact Java/Kotlin/REST impact, rollback, replica, restricted-role, refresh and lifecycle assertions remain enabled and passed. Parsed YAML, compiled all12 inline Python blocks, and executed report verification gates against actual367 local XML cases; complete diff review and `git diff --check` passed. Prior missed-event commit9adaa14 is accepted by CI45875224860: actual366 cases, zero failures/errors/skips, plus every named gate/script/restore step (`target/ci-9adaa14-reports`, `target/ci-9adaa14-steps.tsv`). App slice exact-SHA CI remains pending; expected367 cases. Independent configuration-discovery files are still unvalidated and excluded from this App commit. Overall NOT READY FOR PRODUCTION; continue remaining PRD implementation.


### Published configuration discovery and acceptance isolation — 2026-11-27

The authorized configuration endpoint observes regular tracked manifests/languages at the exact published Git commit and returns UUID/revision/generation provenance. Root and nested Maven/Gradle/Node/Python/Go/Rust descriptors and context metadata preserve repository-relative paths; source-controlled metadata cannot apply administrative settings or commands. Discovery is bounded and explicitly flags partial results. No build/plugin execution, arbitrary filesystem reads or new MCP tool was added.

The real Git unit fixture verifies root and nested descriptors including tracked build/pom.xml, immutable commit reads despite working-tree deletion, untracked exclusion, symlink exclusion and no metadata-content disclosure. Actual HTTP acceptance verifies missing/invalid keys401, previous-owner/disabled/revoked access404, correct new-owner UUID/revision/branch/type/generation/commit, exact manifests/languages/build systems, untracked mirror settings exclusion and unchanged team despite malicious source metadata. Final targeted cases2 passed (`target/configuration-discovery-http-final.log`); full unit352 passed (`target/configuration-discovery-unit.log`), zero failures/errors/skips. Full16-case integration and exact-SHA CI remain pending.

A repeated local run exposed a fixture race: startup refresh claimed old catalog work while setup removed the previous run's fixed mirror path. Per-run schema and mirror roots now isolate runs, retaining scheduled refresh and all acceptance assertions. A final Spring TestExecutionListener removes only the isolated schema after normal DirtiesContext shutdown; explicit manual context closure was rejected because Spring's cache listeners attempted to restart it. Corrected teardown passed, and the owned PostgreSQL instance reports zero remaining shared_impact_* fixture schemas. The exact code_context_test guard remains enforced before setup and schema removal.

Accepted App-revocation baseline cb8de66556d1ee2b03deca903ac8999ac9435429 passed CI45878147548: downloaded367 cases (351unit+16integration), zero failures/errors/skips plus all named/script/restore gates (`target/ci-cb8de66-reports`, `target/ci-cb8de66-steps.tsv`). This supersedes its earlier pending entries. Remaining Phase2 incremental Graphify/context work, Phase3 OS isolation and later mandatory PRD phases are actionable/open; external live-provider, staging, benchmark/client and organization approvals remain separate. Overall NOT READY FOR PRODUCTION.


Final discovery validation:352 Java21 unit/regression cases and16 real-service integration cases passed, zero failures/errors/skips (`target/configuration-discovery-unit.log`, `target/configuration-discovery-full-acceptance.log`). The full run exercised all four unchanged named shared-impact methods plus new metadata assertions in the lifecycle scenario, including class shutdown/schema cleanup. YAML parsing, all inline Python compilation, actual XML report-gate execution (368 cases), complete diff review and `git diff --check` passed. Exact-SHA CI remains pending; expected368 cases. Local pinned-Graphify warm-state probe separately demonstrated1of2 actual files extracted versus2of2 cold, with exact normalized node/link equality across relocated roots; this is implementation research, not a claim that the production pipeline is already incremental. Continue Phase2 using generation-scoped isolated state and preserve all existing acceptance.


## Core implementation batch: incremental Graphify and populated-schema restore

**Status: IMPLEMENTED_UNVERIFIED** pending the consolidated integration run and exact-commit CI. Native Graphify whole-graph incremental state was experimentally unsafe for rename/deletion; old relationships survived. The implementation instead reuses attested AST caches and performs global relationship reconstruction. Small real-CLI edit, rename, deletion and move probes matched clean extraction with measured cache hits. This is extraction reuse, not merely unchanged SQL-row copying.

Implemented generation-isolated immutable sources/output/HOME; published-baseline/revision/engine/digest eligibility; unique-blob rename tracking; conservative global input invalidation; bounded cache storage; source inode reuse; persisted native extraction provenance (forward V19); and durable generation-workspace retention cleanup. Changed source files never overwrite the published source inode. A failed/unpublished candidate is never selected as the published baseline. No old resolved graph is copied.

Current evidence: ten focused Java tests passed; six shell regression tests passed; CI YAML parsed; actual PostgreSQL17 logical backup/restore preserved the isolated acceptance tables and all public tables, Flyway, pgvector and pre-mutation witness (`target/restore-schema-handoff-drill.log`). The existing Graphify real-service gate now checks native cache reuse and exact clean native-node/edge equivalence across edit/delete/move/configuration changes while retaining vector and HTTP MCP assertions. Consolidated results will be recorded after execution; no acceptance or production-readiness claim follows from compilation alone.

Remaining core work remains explicit: incremental contract/dependency maintenance; enforced OS execution isolation before untrusted Gradle execution; full Maven reactor/Gradle dependency intelligence; general cross-repository method-chain propagation/proposed-change parity. Live-provider/staging/client/operator certification and representative capacity/DR evidence remain distinct external prerequisites.


Consolidated local validation completed on Java21: **359 unit/regression tests +16 real PostgreSQL/Graphify/Ollama/Zoekt/HTTP MCP integration cases =375 passed**, zero failures/errors/skips. The Graphify gate includes configuration invalidation as well as edit/delete/move equivalence and actual native cache hits. Separate-JVM consistency/recovery, all four shared impact/lifecycle cases, least privilege, retention, remote Maven, lease/process, onboarding, refresh and App revocation passed. All13 existing CI Python report gates passed against the actual XML. Six shell tests, YAML parsing, shell syntax and `git diff --check` passed. The post-suite actual PostgreSQL17 restore drill preserved public and populated isolated acceptance tables, Flyway, pgvector and the pre-mutation witness. Logs: `target/incremental-context-{unit,full-acceptance,restore-drill}.log`. Exact-commit GitHub CI remains pending until push; this evidence does not certify the other remaining PRD blocks.


## Accepted incremental Graphify baseline and raw contract maintenance

CI45940651979 **SUCCESS** on exactly `9117d3b047b15b80f793968267cd4f1db6a4eb1b`. Downloaded actual XML confirms359 unit+16 integration=375 passed, zero failures/errors/skips. All workflow steps, including populated-schema restore and named report gates, succeeded. The earlier f78 restore failure is closed by retaining and validating the actual acceptance schema; population checks were preserved.

The next incremental contract block is **IMPLEMENTED_UNVERIFIED** pending consolidated validation and exact-commit CI. Five commit-independent static extractor families (`cache`, `config`, `database`, `enum`, `string_format`) explicitly declare their complete source suffixes. Their raw exports/imports may be reused only from the published generation of the same repository and configuration revision, with matching extractor/generator versions and framed, sorted path/blob fingerprints. Build/ignore/language configuration changes invalidate reuse conservatively. Unknown extractors default to no reuse. Raw results are stored before enrichment; current-commit metadata, Kotlin ABI enrichment and current-generation graph binding always execute again.

Forward V20 stores generation-owned raw extraction and reuse provenance with cascade deletion. Invalid serialized state causes a cold rebuild; unavailable/failed extractors retain reduced-coverage semantics; cache/database infrastructure failures propagate rather than becoming partial success. Oversized raw results remain fully extracted but do not receive the optional16MiB cache entry.

Focused evidence: four unit tests and one actual PostgreSQL test passed, including cold/warm equivalence, current-commit enrichment, input add/delete/rename/configuration invalidation, repository/revision isolation, corrupt-state rejection, unpublished-baseline rejection and retention cascade. The full pipeline gate now asserts actual five-extractor reuse for unrelated Python/TypeScript changes and invalidation for Java/configuration changes. Full-suite evidence follows after execution.

This is incremental reuse at extractor-input scope, not per-file parsing or complete incremental semantic/dependency resolution. Maven/REST raw records contain commit-specific metadata, Kafka can read arbitrary referenced schema files, and protobuf has toolchain inputs; those families continue to rebuild until their complete input/rebasing contracts are implemented. No production-readiness claim is made for those remaining gaps.


Consolidated local validation for raw extraction completed on Java21: **363 unit/regression+17 real-service integration cases =380 passed**, zero failures/errors/skips. Both actual Graphify pipeline cases and the dedicated PostgreSQL raw-extraction case passed, along with all original impact/MCP/security/rollback/recovery/lifecycle cases. All14 CI Python report gates passed against actual XML. Six shell tests, CI YAML parsing and `git diff --check` passed. Actual PostgreSQL17 post-suite backup/restore fingerprinted and preserved public plus populated acceptance tables (including `contract_extractions`), Flyway, pgvector and the pre-mutation witness. Logs: `target/contract-incremental-{unit,full-acceptance,restore-drill}.log`. Exact-commit CI remains pending until this batch is pushed.


## Accepted raw contract baseline and Maven reactor source intelligence

CI45947493513 **SUCCESS** on exactly `b6dbfa4077adcac12b8d89a3e83058d18a325571`; downloaded actual XML confirms363 unit+17 real-service integration=380 passed, zero failures/errors/skips. Every workflow step, all14 report gates and the populated-schema restore passed. Raw reuse for the five opted-in static families has accepted CI evidence; broader incremental semantic/dependency maintenance remains incomplete.

The next reactor block is **IMPLEMENTED_UNVERIFIED** pending consolidated integration and exact-commit CI. The earlier resolver dropped dependencies whose coordinates matched captured projects. It now uses sanitized effective snapshot POMs through a per-reactor workspace reader, collects their mediated external dependency closure and represents internal dependencies as source modules rather than invented JARs. Actual JAR fingerprints bind SHA-256 content; source closures bind repository commit and relative module paths.

Source substitution is scoped to declared aggregation groups. Merely finding another tracked POM with matching coordinates does not authorize source substitution: independent projects continue to resolve approved published artifacts. Ambiguous/duplicate declarations within a group, cyclic aggregation/dependencies, overlapping aggregation and missing/escaping modules produce explicit incomplete resolution. External repository/checksum restrictions and parent/BOM snapshot containment remain unchanged. Build plugins are never executed.

Java source visibility now follows the selected module and its declared transitive reactor closure, excluding undeclared nested/sibling modules. Kotlin modules compile in dependency order with declared peer Java sources and emitted peer Kotlin JARs, allowing mixed-language references. Forward V21 persists `reactor_modules` with existing repository/generation/commit-bound Maven classpath records; generator1.21 invalidates older indexing output.

Focused evidence:16 resolver/layout tests passed (including nearest-version mediation, transitive external dependencies, test/provided scopes, independent matching coordinates, duplicate/cycle rejection and source isolation). The actual Graphify/PostgreSQL/Ollama/Zoekt indexing fixture passed its mixed-language reactor scenario across three commits: resolved Java/Kotlin sibling calls and exact target symbols, an API signature change produces unresolved old callers without overwriting old-generation evidence, upgraded callers resolve to the new target, and an undeclared module remains unresolved. All368 Java21 unit tests passed. The strengthened Graphify gate requires all three exact named cases, retaining the two previous cases. Full-suite results follow after execution.

Limits remain explicit: generated sources/build plugins, non-JAR reactor artifact types and overlapping build selections are not synthesized or executed; unsupported resolution remains incomplete. This does not implement Gradle, OS execution isolation, general cross-repository method-chain parity or production capacity/deployment certification.
