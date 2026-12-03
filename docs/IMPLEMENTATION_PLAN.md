# Implementation plan

Use [development backlog](DEVELOPMENT_BACKLOG.md) for task details and [release checklist](RELEASE_CHECKLIST.md) for evidence. Current decision is **NO-GO**. The existing application, relational stores, worker, MCP server and legacy tool contracts are the implementation base.

| Milestone | Critical path | Parallel work | Required exit evidence |
| --- | --- | --- | --- |
| 0. Set scope and build the evaluation baseline | CCP-25, start CCP-13 | CCP-17 boundary review, CCP-01 source design, CCP-20 manifest preflight, CCP-14 upgrade/restore preparation | Record pilot sources, access approvals and acceptance thresholds. Run synthetic scorer/regression and retire only contradicted claims from the ledger. |
| 1. Make text, revisions, MCP and claims trustworthy | CCP-01 → CCP-03 and CCP-04 | CCP-17 → CCP-20 packaging, CCP-15 metric instrumentation | Git push with delayed analysis yields searchable new text and explicit complete pointer. Historical SHA survives branch advance. HTTP tests distinguish unavailable, partial and empty results. Duplicate intents do not duplicate publication. |
| 2. Stabilize snapshots, symbol evidence and contracts | CCP-02 after parent/readiness contract, CCP-05 → CCP-06, CCP-07 and CCP-08 | Begin CCP-11 metadata policy adapter and CCP-12 rules fixtures. Start bounded integration preparation against an approved namespace | Warm/cold and PR overlay equivalence, real dependency-bearing SCIP, accountably unsupported scopes, pinned semantic facts and REST/event changes. Preserve existing Maven/Kotlin and legacy MCP assertions. |
| 3. Complete agent queries using shared sources | CCP-05/08 → CCP-09 static and CCP-10 runtime → integrated traversal. Finish CCP-11/12 and CCP-13 | Platform metrics, provider/IdP approvals, live registry/OTel credentials and staging volume wiring | Each tool yields bounded typed evidence. Mixed-graph ACL and retention prove isolation. Writing/review/RCA fixtures use the intended branch, PR or deployed revision and hard-case outcomes. Internal benchmark has reviewed dataset and scoring. |
| 4. Certify operational and release candidate behavior | CCP-20 → CCP-18, CCP-19 and CCP-14. Then CCP-22 and CCP-16 | Stage agent clients under CCP-21 when their dependencies pass. CCP-23 only after CCP-13 decision | Authorized environment shows provider identity/ACLs, recovery and upgrade drills, failure controls, live telemetry and accepted successful-request/push latency. Publish exact candidate artifacts. |
| 5. Decide release and adopt clients | CCP-24, then CCP-21 per agent stage | Quantify residual optional scope and record any approved deferrals | Exact image/source candidate, acceptance checklist, configuration versions, owner sign-off and rollback proof. Widen each agent only when its own gates are evidenced. |

## Incremental execution

1. Use one slice per dependency cluster. Pin the pre-change fixture and status outcome. Add a regression at the nearest critical entry point, then run focused tests, the authenticated service path and named CI gates for the slice.
2. Prefer changes in existing data/lease/search and MCP paths. Keep database migrations forward-only and compatible with approved upgrades. Baseline a CPU, database or I/O problem before tuning it.
3. Record the SHA, command, fixture, test counts and observed results beside the task. Update affected matrix rows only when their full acceptance is demonstrated. A static finding can establish a gap. Production acceptance requires representative environment evidence.
4. Prepare code and disposable fixtures while environment owners arrange credentials/staging. Keep provider, cluster and recovery certification pending until actual outcomes are archived.
5. At the next development session, start **CCP-01**. Use `IndexingService.process`, `RepositoryStore.resolveGeneration`, `ZoektSearchService` and `GenerationRetentionService` to define the default TEXT pointer and retained-generation behavior. Use one real PostgreSQL/Zoekt SL fixture that pauses or fails analysis, then queries the old and new default/explicit revisions. Start CCP-17 and CCP-25 independently.

## Explicit gates for narrower rollout

An isolated functional demonstration can use the existing source-equivalent CI baseline, approved fixture source and documented coverage. A pilot handling organization source needs staging, permissions/identity, security, lifecycle/recovery, workload and product-scope gates for the claims it makes. A full release needs all in-scope mandatory product and operational gates, supported upgrades, successful full acceptance, and per-agent certification before widening that agent. Use the decision criteria in the [release checklist](RELEASE_CHECKLIST.md).
