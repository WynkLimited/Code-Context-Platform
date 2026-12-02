# Operator certification handover

**Scope:** genuine external certification only. Feature-branch technical acceptance is **CONDITIONAL GO** at `a242dee` / subsequent green SHAs on `codex/production-context-evolution`.  
**Do not** use the configured production GKE context for these drills. **Do not** merge or deploy to production from this document alone.

Each procedure lists prerequisites, commands, expected output, acceptance criteria and rollback.

---

## 1. Organization Schema Registry

**Prerequisites**
- HTTPS registry endpoint and allowlisted DNS name.
- Repository→subject bindings for pilot repositories.
- Read credentials that cannot mutate subjects (compatibility API only).
- Platform config: `code-context.schema-registry-url`, `schema-registry-hosts`, `schema-registry-bindings`, optional `schema-registry-authorization`.

**Procedure**
1. Configure the allowlist host and bindings; restart one non-prod replica.
2. Call authenticated MCP `contract_diff` with `registrySubject` and explicit `registryBefore` / `registryAfter`.
3. Confirm response includes `status=EVIDENCE_AVAILABLE`, `compatibility.evaluatedModes.*.mutatesRegistry=false`, and mode results for BACKWARD/FORWARD/FULL (+ transitive).

**Expected**
- No `PUT`/`POST` to `/subjects` (compatibility POST only).
- Invalid subject or host → hard failure, not silent empty success.

**Acceptance**
- Compatible and incompatible Avro/Protobuf/JSON Schema pairs match registry policy evaluation.
- Multi-repo consumer impact still uses exact commits.

**Rollback**
- Clear registry URL/hosts to disable; prior contract intelligence remains AST/oasdiff-based.

---

## 2. Organization Prometheus / OpenTelemetry

**Prerequisites**
- Prometheus (or Collector→Prometheus) exposing `traces_service_graph_request_total` with `client_deployment_id` and `server_deployment_id`.
- Allowlisted HTTPS host; environment name matching deployment rows.
- Config: `code-context.runtime-prometheus-url`, `runtime-prometheus-hosts`, `runtime-environment`.

**Procedure**
1. Register two deployment IDs via admin deployment APIs for the same environment.
2. Ensure service-graph counters include those UUIDs.
3. Wait for `RuntimeTelemetryIngester` poll; query `runtime_observations` and MCP `incident_context`.

**Expected**
- Observations stored as `kind=SERVICE` with empty method destination.
- Checkpoints reach `SUCCEEDED`; retries on transient query failures.
- Missing deployment identity → rejected observation, not invented method execution.

**Acceptance**
- Duplicate windows idempotent; counter resets rejected; delayed evidence accepted within lookback.
- Concurrent deployments distinguished by exact commit.

**Rollback**
- Blank prometheus URL/hosts disables ingestion; static incident context remains.

---

## 3. Non-production Kubernetes smoke

**Prerequisites**
- Dedicated non-prod kubecontext (never production GKE).
- Images built from the certified feature-branch SHA.
- Secrets for DB, API keys, MCP JWKS, webhook, Git token.

**Procedure**
```bash
kubectl --context <nonprod> apply -f deploy/k8s/namespace.yaml
kubectl --context <nonprod> apply -f deploy/k8s/storage.yaml
kubectl --context <nonprod> apply -f deploy/k8s/network-policy.yaml
kubectl --context <nonprod> apply -f deploy/k8s/postgres.yaml -f deploy/k8s/postgres-init.yaml
kubectl --context <nonprod> apply -f deploy/k8s/zoekt.yaml -f deploy/k8s/ollama.yaml
kubectl --context <nonprod> apply -f deploy/k8s/configmap.yaml  # then secrets
kubectl --context <nonprod> apply -f deploy/k8s/app.yaml -f deploy/k8s/ingress.yaml
kubectl --context <nonprod> -n code-context rollout status deploy/code-context
kubectl --context <nonprod> -n code-context get pods
curl -fsS -H "Authorization: Bearer <mcp>" https://<ingress>/actuator/health/readiness
```

**Expected**
- Ready pods; readiness/liveness succeeding.
- NetworkPolicy present; app `runAsNonRoot`; resource requests/limits as in manifests.

**Acceptance**
- Authenticated MCP `search`/`symbol`/`impact` against a pilot repo.
- SCIP outbox/inbox mounts writable/readable as designed.

**Rollback**
```bash
kubectl --context <nonprod> -n code-context delete -f deploy/k8s/app.yaml
# retain PVCs until data retention decision; then delete namespace
```

---

## 4. Resource limits and NetworkPolicy

**Prerequisites:** non-prod cluster with policy enforcement enabled.

**Procedure**
```bash
kubectl --context <nonprod> -n code-context get networkpolicy
kubectl --context <nonprod> -n code-context describe deploy/code-context | rg -n 'Limits|Requests|runAsNonRoot'
# Optional: attempt an egress probe from the app pod to a blocked destination; expect denial
```

**Acceptance:** documented CPU/memory limits enforced; unauthorized egress denied.

**Rollback:** restore prior NetworkPolicy YAML revision.

---

## 5. Production-scale performance validation

**Prerequisites**
- Hardware meeting agreed pilot footprint (docs cite ≥32 GiB class; Mac fixtures are not certification).
- Representative repository set (4–10 repos including one large).
- `scripts/mcp-tool-latency-probe.py` and push/index instrumentation.

**Procedure**
```bash
CCP_API_KEY=... python3 scripts/mcp-tool-latency-probe.py \
  --url https://<nonprod>/mcp -n 48 \
  --repositories owner/repo-a,owner/repo-b,owner/repo-c,owner/repo-d
# Capture push→Zoekt searchable p95 including queue delay from PlatformMetrics / logs
# Capture incremental vs full index durations and analyzer execution counts from index logs
```

**HLD targets**
- Push searchable ≤ 60 s p95.
- Bounded interactive MCP ≤ 300 ms p95.
- Record errors/timeouts/incomplete rates and response sizes.

**Acceptance:** measured numbers attached to the release record; no coverage reduction to hit latency.

**Rollback:** revert config/worker concurrency only; do not drop analyzers.

---

## 6. WAL archival, RPO and RTO

**Prerequisites**
- Disposable or non-prod PostgreSQL with `archive_mode=on` and durable WAL archive.
- Prior disposable drill evidence may be reused; production sign-off still required.

**Procedure**
1. Base backup; insert witness rows; note `PITR_TARGET_TIME`.
2. Mutate after target; restore to target into an isolated instance.
3. Run:
```bash
export PITR_RESTORE_URL='postgresql://...'
export PITR_TARGET_TIME='...'
export EXPECTED_FLYWAY='28'   # or current
export EXPECTED_REPO_KEY='owner/name'
export EXPECTED_COMMIT='<40-hex>'
export MCP_URL='https://...' MCP_BEARER='...'
bash scripts/pitr-restore-drill.sh
```
4. Authenticated MCP `symbol`/`read` against restored data; reconcile Git mirror and Zoekt generation dirs.

**Acceptance:** measured RPO/RTO within policy; MCP retrieval exact; no production DB targeted.

**Rollback:** discard restore instance; leave primary untouched.

---

## 7. Production identity and secrets

**Prerequisites:** secret store; MCP JWKS; team/admin API keys; webhook secret; GitHub App key if used.

**Procedure**
1. Mount JWKS and keys as files (never commit).
2. Set audience-bound MCP issuer/audience; rotate a key and confirm old tokens fail.
3. Verify repository ACL denials across all ten canonical tools and five legacy names.

**Acceptance:** bearer audience enforced; key rotation invalidates prior tokens; cross-team tools return empty/error without source leakage.

**Rollback:** restore previous JWKS revision; revoke interim keys.

---

## 8. External SCIP producer wiring (operator-owned)

**Verified locally/CI (no manual inbox placement):**  
`Push/PR → durable outbox request → scripts/ci/scip-outbox-producer.sh → scripts/ci/run-isolated-scip-java.sh → inbox → late poll → reindex → MCP precise`.

**Exact remaining configuration for real EXTERNAL_CI**
1. Mount `CODE_CONTEXT_SCIP_REQUEST_OUTBOX` and `CODE_CONTEXT_SCIP_INBOX` as shared volumes between the app and the CI producer worker.
2. Provision digest-pinned jars (`tools/scip-java-0.14.2` or equivalent) and the pinned Temurin image used by `run-isolated-scip-java.sh`.
3. On each fulfilled request, check out the exact commit into `SCIP_SOURCE_ROOT` and run `scripts/ci/scip-outbox-producer.sh` (or the org’s equivalent worker invoking the same runner).
4. Confirm `GET /api/index-jobs/scip/{owner}/{name}/{commit}` reaches `INGESTED` and MCP `symbol`/`neighbors` `precise.status=AVAILABLE_FOR_INDEXED_DOCUMENTS`.

**Acceptance:** producer path above without hand-copying `.scip` files; multi-repo outbox skips non-matching HEAD checkouts.

**Rollback:** leave producer mode `external` with empty inbox; AST/Kotlin/Graphify intelligence remains.

---

## Explicit non-goals
- MultiRepo-Code-Review-Agent MCP migration (separate assignment).
- Kotlin SCIP generation (unsupported; Kotlin compiler analysis retained).
- Using production GKE or production databases for drills.
