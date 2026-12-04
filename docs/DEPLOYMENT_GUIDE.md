# Deployment guide — staging (sequential)

**Verified implementation SHA:** `f895a5aa22c9cbc22afcf2af89df7fcf50b4f972`  
**Hosted CI (mandatory gates green):** https://github.com/WynkLimited/Code-Context-Platform/actions/runs/47186125079  
**Production readiness:** NO-GO until the staging steps below succeed in a real non-prod cluster.

Actor key: **You** = application/repo owner with kubectl to a *staging* context. **DevOps** = cluster, secrets, DNS, IdP, storage class, network policy owners.

---

## 0. Prerequisites (blockers before apply)

| Prerequisite | Who | Evidence required |
| --- | --- | --- |
| Staging Kubernetes namespace allowance (`code-context` or agreed name) | DevOps | Context name + RBAC for apply |
| Storage classes supporting RWO + RWX (`scip-inbox`/`scip-outbox`/`zoekt-data` need RWX) | DevOps | `kubectl get storageclass` |
| Container registry push rights for `code-context-platform:<tag>` | DevOps / You | Image push succeeds |
| Secrets values (never commit): DB password, team/admin API keys, webhook secret, Git token, MCP JWT issuer/audience/JWKS | You draft; DevOps stores in cluster Secret | Secret exists |
| GitHub App (or PAT) with repo read + webhook delivery to staging ingress | DevOps + You | Installation ID / webhook URL |
| Optional: Schema Registry URL/hosts, Prometheus/OTel URL for runtime edges | DevOps | Reachable from pod network |
| Optional: signed CCP-25 pilot scope before enabling provider metadata | You + security | Filled `docs/PILOT_SCOPE_RECORD_TEMPLATE.md` |

Confirm context is **not** production:

```bash
kubectl config current-context
kubectl config view --minify -o jsonpath='{.contexts[0].context.cluster}{"\n"}'
# Abort if this is a production GKE/project context.
```

---

## 1. Freeze and build the staging image (You)

```bash
git fetch origin
git checkout f895a5aa22c9cbc22afcf2af89df7fcf50b4f972
# Build using your org's approved Dockerfile / CI image job.
# Replace REGISTRY and TAG with staging values; pin by digest after push.
export REGISTRY=registry.example.com/code-context
export TAG=staging-f895a5a
docker build -t "${REGISTRY}/code-context-platform:${TAG}" .
docker push "${REGISTRY}/code-context-platform:${TAG}"
docker image inspect "${REGISTRY}/code-context-platform:${TAG}" --format '{{index .RepoDigests 0}}'
# Record IMAGE_DIGEST=registry...@sha256:...
```

Update image references in apply set (or kustomize overlay) to the **digest**, not `:latest`.

---

## 2. Create namespace, secrets, config (You + DevOps)

```bash
export NS=code-context
kubectl apply -f deploy/k8s/namespace.yaml

# DevOps: create Secret (example keys match deploy/k8s/app.yaml)
kubectl -n "$NS" create secret generic code-context-secrets \
  --from-literal=database-password='REDACTED' \
  --from-literal=team-api-keys='integration=REDACTED' \
  --from-literal=admin-api-keys='admin=REDACTED' \
  --from-literal=webhook-secret='REDACTED' \
  --from-literal=git-access-token='REDACTED' \
  --from-literal=mcp-jwt-issuer='https://idp.example/issuer' \
  --from-literal=mcp-jwt-audience='code-context-mcp' \
  --from-file=mcp-public-jwks=./public-jwks.json \
  --dry-run=client -o yaml | kubectl apply -f -
```

Edit `deploy/k8s/configmap.yaml` for staging before apply:

- `DATABASE_URL` / `DATABASE_USER` → staging Postgres service
- `MCP_ALLOWED_ORIGINS` → staging UI/agent origins
- `GIT_ALLOWED_HOSTS` → `github.com` (or enterprise host)
- Keep `CODE_CONTEXT_PROVIDER_METADATA_ENABLED=false` and `CODE_CONTEXT_HYBRID_RETRIEVAL_ENABLED=false` until owners sign CCP-25 / CCP-23
- Fill `CODE_CONTEXT_SCHEMA_REGISTRY_*` and `CODE_CONTEXT_RUNTIME_PROMETHEUS_*` only when DevOps provides endpoints

```bash
kubectl apply -f deploy/k8s/configmap.yaml
```

---

## 3. Storage and data plane (DevOps lead; You can apply if RBAC allows)

```bash
# Ensure StorageClass names match cluster; edit PVCs if required.
kubectl apply -f deploy/k8s/storage.yaml
kubectl apply -f deploy/k8s/postgres.yaml
kubectl apply -f deploy/k8s/postgres-init.yaml   # roles/extensions bootstrap
kubectl apply -f deploy/k8s/zoekt.yaml
kubectl apply -f deploy/k8s/ollama.yaml
kubectl -n "$NS" rollout status deploy/postgres --timeout=300s
kubectl -n "$NS" rollout status deploy/zoekt --timeout=300s
kubectl -n "$NS" rollout status deploy/ollama --timeout=600s
# Pull embedding + graphify models inside ollama pod (names from ConfigMap)
kubectl -n "$NS" exec deploy/ollama -- ollama pull qwen3-embedding:0.6b
kubectl -n "$NS" exec deploy/ollama -- ollama pull qwen3:0.6b
```

---

## 4. Network, app, SCIP producer, preflight (You + DevOps)

```bash
kubectl apply -f deploy/k8s/network-policy.yaml   # DevOps must validate DNS/egress allowlists
# Patch app.yaml image to IMAGE_DIGEST first
kubectl apply -f deploy/k8s/app.yaml
kubectl apply -f deploy/k8s/scip-producer.yaml
kubectl apply -f deploy/k8s/ingress.yaml          # DevOps: DNS + TLS
kubectl delete job -n "$NS" code-context-preflight --ignore-not-found
kubectl apply -f deploy/k8s/preflight-job.yaml
kubectl -n "$NS" wait --for=condition=complete job/code-context-preflight --timeout=180s
kubectl -n "$NS" rollout status deploy/code-context --timeout=600s
kubectl -n "$NS" get pdb code-context
```

---

## 5. Validation (You)

```bash
# Health
kubectl -n "$NS" exec deploy/code-context -- wget -qO- http://127.0.0.1:8080/actuator/health/readiness

# Metrics scrape path (DevOps wires Prometheus); spot-check locally:
kubectl -n "$NS" port-forward deploy/code-context 8080:8080 &
curl -sS -H "Authorization: Bearer $TEAM_API_KEY" http://127.0.0.1:8080/actuator/prometheus | head

# Onboard a pilot repo (replace owner/name/URL)
curl -sS -X POST -H "Authorization: Bearer $ADMIN_API_KEY" -H 'Content-Type: application/json' \
  -d '{"owner":"ORG","name":"pilot-lib","cloneUrl":"https://github.com/ORG/pilot-lib.git"}' \
  http://127.0.0.1:8080/api/repositories

# Await index job success via admin/jobs API or DB, then MCP smoke:
python3 scripts/examples/mcp-context.py   # or curl MCP tools with team key

# Optional adapter smokes (need live URLs in ConfigMap):
CODE_CONTEXT_SCHEMA_REGISTRY_URL=... python3 scripts/schema-registry-otel-smoke.py
bash scripts/fault-drill-local.sh zoekt-unreachable --dry-run
```

Flyway must report V32 applied on staging DB (`flyway_schema_history`). Provider metadata remains withheld until CCP-25 is signed.

---

## 6. Recovery drills on staging (You + DevOps)

```bash
# Logical backup/restore against an *isolated* staging clone (not the live writer):
# Follow scripts/ci-postgres-restore-drill.sh pattern with staging credentials.
# Whole-env / PITR (requires DevOps restore target + WAL archive):
CCP_DRILL_DRY_RUN=1 bash scripts/whole-env-restore-drill.sh
# When DevOps provides restore host:
# bash scripts/pitr-restore-drill.sh   # measure RPO/RTO; record in release notes
bash scripts/upgrade-baseline-drill.sh
```

---

## 7. Rollback (You executes; DevOps if PVC/DB restore needed)

```bash
# App rollback to previous digest
kubectl -n "$NS" set image deploy/code-context app="${REGISTRY}/code-context-platform@sha256:PREVIOUS"
kubectl -n "$NS" rollout status deploy/code-context --timeout=600s
kubectl -n "$NS" rollout undo deploy/code-context   # alternative

# If schema migration must be reversed: restore from pre-upgrade logical dump / PITR
# onto a disposable DB, validate, then cut traffic — do not drop live PVCs casually.
kubectl -n "$NS" get pvc
```

Failed rollout: leave previous ReplicaSet; PDB `maxUnavailable: 0` blocks voluntary disruption of the single replica — coordinate Maintenance window with DevOps before drain.

---

## 8. Who does what (checklist)

| Activity | You | DevOps / others |
| --- | --- | --- |
| Checkout `f895a5a`, build/push image, record digest | Yes | Registry credentials if needed |
| Fill ConfigMap non-secret staging URLs | Yes | Provide Registry/Prometheus/IdP URLs |
| Create/rotate `code-context-secrets` | Draft values | Store/apply in cluster; JWKS from IdP |
| Apply namespace/PVC/Postgres/Zoekt/Ollama/NetworkPolicy | If RBAC | StorageClass, RWX, egress DNS, TLS/DNS |
| Apply app + SCIP producer + preflight | Yes | Approve network path for producer if separate |
| GitHub App install + webhook | Request | Create App / install / rotate |
| Prometheus scrape + alert fire test | Request rules (`deploy/prometheus/alerts.yaml`) | Scrape config + Alertmanager |
| WAL/PITR target + RPO/RTO measurement | Run script once target exists | Provide restore host + WAL |
| Sign CCP-25 pilot scope / enable provider metadata | Author + sign | Security co-sign |
| CCP-23 hybrid enable | Decision doc | Capacity/benchmark owners |
| Production cut / CCP-24 G01–G11 on digest | Checklist | Change window + GO/NO-GO |

---

## Runtime versions (approved)

- Java 21, Spring Boot 4, Spring AI 2.x
- PostgreSQL 17 + pgvector
- Zoekt, Graphify (optional), Ollama + Qwen3-Embedding
- Git

## Independent deployment acceptance

Build and deploy using **only** this repository. MultiRepo-Code-Review-Agent must not be present on the classpath, in CI caches as a product dependency, or at runtime.

```bash
# Hosted evidence already green for f895a5a — do not re-dispatch unchanged CI for the same SHA.
```
