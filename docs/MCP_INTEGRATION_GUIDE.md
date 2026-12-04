# MCP integration guide

## Endpoint

- Protocol: Streamable HTTP MCP (`spring.ai.mcp.server.protocol=STREAMABLE`)
- Path: `/mcp` (configurable via `spring.ai.mcp.server.streamable-http.mcp-endpoint`)
- Production MCP uses a short-lived `Authorization: Bearer <access-token>` with the configured audience. Local compatibility mode accepts `X-API-Key: <team-api-key>`.

## Tools

| Tool | Purpose |
|---|---|
| `search_code` | Exact/regex Zoekt search across authorized repositories |
| `read_file` | UTF-8 file content at published commit (optional line range) |
| `find_symbol` | Symbol definitions with file/line evidence |
| `get_neighbors` | Direct callers/callees with evidence |
| `semantic_search` | Local Ollama embedding + pgvector similarity |
| `impact_analysis` | Contract generation compare + semantic method impacts; optional `oldSignature`/`newSignature` |

## Commit-pinned context

Send an authenticated `POST /api/repositories/{owner}/{name}/snapshots/{commit}` with the full Git SHA to queue an isolated snapshot. The response contains a job ID. Check `GET /api/index-jobs/{jobId}` for completion before requesting indexed context. The source commit must be available in the repository mirror after synchronization. A snapshot follows the generation retention policy and leaves default-branch publication unchanged.

| Tool | Revision parameters and evidence |
|---|---|
| `search`, `read`, `symbol`, `neighbors` | Repository and optional `commit` containing an exact SHA, `refs/heads/...` or `refs/tags/...`. Omitting it selects the default branch’s published generation. |
| `semantic_search` | The legacy result format accepts a SHA or full branch or tag ref in `commit` alongside a repository. |
| `history` | First-parent Git history, or bounded file blame and declared CODEOWNERS evidence with `path`, `startLine` and `endLine`. |
| `contract_diff` | Exact `beforeCommit` and `afterCommit`, with optional `openApiPath` for oasdiff or explicit Schema Registry versions for registry evidence. |
| `impact` | Exact provider `baseCommit` and `headCommit`. Omit `consumerCommits` to auto-discover authorized consumers at published default-branch revisions (`revisionPolicy=PUBLISHED_DEFAULT_BRANCH`). Supply `consumerCommits` for deterministic explicit SHAs. Optional `hops` is bounded to 1–3. |
| `pr_context` | A tracked `pullNumber` or exact `baseCommit` and `headCommit`. Includes Git merge-base evidence, paginated file changes, definitions, contracts and impact. Omit `consumerCommits` for automatic authorized consumer discovery; supply them only for deterministic overrides. |
| `incident_context` | A repository, service, environment and ISO 8601 `asOf` cutoff. Includes deployed SHAs, artifact digests, version transitions and authorized runtime observations. |

For review, queue the base and head commits, then invoke `pr_context` with those SHAs. If it returns `MERGE_BASE_NOT_INDEXED`, queue the reported merge base and repeat. The tool reports when comparison evidence is incomplete, including multiple merge bases and consumers whose exact revisions are unavailable. The caller performs review reasoning.

## Executable agent examples

Set `CCP_EXAMPLE_BEARER` for a production endpoint or `CCP_EXAMPLE_API_KEY` for local compatibility mode. The writing example searches the default branch. The review example compares already indexed commits and returns evidence for the review agent.

```sh
python3 scripts/examples/mcp-context.py writing owner/repository 'regex:class Order'
python3 scripts/examples/mcp-context.py review owner/repository "$BASE_SHA" "$HEAD_SHA"
python3 scripts/examples/mcp-context.py rca owner/repository service production "$INCIDENT_CUTOFF"
```

Pass `--url` before the mode to use a different endpoint. A review-agent migration can bind its Git or provider PR IDs to the exact commit inputs and consume the returned file, definition and contract evidence. Keep the agent's existing review decisions and recover missing evidence using the provider's PR context.

## Revision and evidence producers

- Subscribe GitHub to `push` and `pull_request` deliveries. The branch and tag worker reads the ref advertised by the registered origin. Supported PR lifecycle deliveries carry exact base and head SHAs. Equal provider timestamps with conflicting state produce an explicit ambiguous state.
- Poll `GET /api/index-jobs/readiness/{owner}/{name}?after=<cursor>` for durable per-repository capability events. Keep the `next` cursor. New isolated snapshots can publish text before embedding initialization. Unqualified legacy queries continue to use the fully published default-branch generation.
- Use a repository administrator key to submit `PUT /api/repositories/{owner}/{name}/deployments/{id}` with service, environment, commit, artifact digest and start time. Each rollout or rollback uses a separate deployment ID. Close a deployment with `PUT …/deployments/{id}/end`. Multiple deployments can be active simultaneously.
- Production runtime ingestion: set `CODE_CONTEXT_RUNTIME_PROMETHEUS_URL`, `CODE_CONTEXT_RUNTIME_PROMETHEUS_HOSTS` and `CODE_CONTEXT_RUNTIME_ENVIRONMENT`. The platform schedules durable windows against `traces_service_graph_request_total`, validates deployment identity and counter monotonicity, and stores service-level observations. The offline importer remains available: configure the Collector’s `service_graph` connector with the `deployment.id` span dimension and run `python3 scripts/ingest-service-graph.py range.json deployments.json --url "$CCP_ORIGIN"` with `CCP_RUNTIME_ADMIN_KEY`. Counter resets or missing deployment identity are rejected. [OpenTelemetry service-graph connector](https://github.com/open-telemetry/opentelemetry-collector-contrib/blob/main/connector/servicegraphconnector/README.md)

## Precise symbols and contract adapters

Push and PR indexing enqueue durable SCIP generation requests automatically. Trusted CI producers consume request descriptors from `CODE_CONTEXT_SCIP_REQUEST_OUTBOX` (`<repoUuid>/<commit>.request.json`) and write validated artifacts into `CODE_CONTEXT_SCIP_INBOX`. Late artifacts trigger re-index through the existing job queue. Generate artifacts with `scripts/ci/run-isolated-scip-java.sh` (digest-pinned Java 21 image, read-only source/tooling, no network, bounded CPU/memory/pids/output/time). The manifest requires `commit`, `scipJavaVersion`, `sha256` and `blobs`; optional `producer`, `dependencyFingerprint`, `moduleIdentity`, `compilerVersion` and `indexerVersion` strengthen provenance. Kotlin SCIP remains unsupported; retain compiler-backed Kotlin analysis. Poll `GET /api/index-jobs/scip/{owner}/{name}/{commit}` for request state. The wire descriptor is pinned to upstream SCIP commit `d90524973268a692fb57ca25e41f6c6f73a7ca33`.

Set `CODE_CONTEXT_OASDIFF_EXECUTABLE` and `CODE_CONTEXT_OASDIFF_SHA256` for a checksum-verified oasdiff binary. `contract_diff` with `openApiPath` resolves repository-relative split OpenAPI references from the exact commits, rejects path escape/SSRF/cycles, and keeps self-contained specs working.

For registry evidence set `CODE_CONTEXT_SCHEMA_REGISTRY_URL`, `CODE_CONTEXT_SCHEMA_REGISTRY_HOSTS`, and `CODE_CONTEXT_SCHEMA_REGISTRY_BINDINGS`. The bindings are a JSON object mapping repository keys to allowed subject names. Supply `CODE_CONTEXT_SCHEMA_REGISTRY_AUTHORIZATION` using a read-only credential. Request `registrySubject`, `registryBefore` and `registryAfter` together. Results include schema digests, version references, the live `currentPolicy`, and non-mutating compatibility evaluations under BACKWARD/FORWARD/FULL and transitive modes. Live policy is not treated as historical policy. The registry integration does not register schemas.

## Production identity

Configure `MCP_JWT_ISSUER`, `MCP_JWT_AUDIENCE` and `MCP_JWT_PUBLIC_JWKS_FILE`. Tokens use RS256, the `at+jwt` type, a key ID from the public JWKS, a signed `team` claim, and a lifetime of at most 15 minutes. API keys still authorize the management and producer REST endpoints. Kubernetes reads these settings and the public key set from `code-context-secrets`.

## Agent configuration notes

- Keep `mcp-allowed-origins` tight for browser-based clients.
- Dual-key rotation: configure `team=current\|previous` during overlap; drop previous to revoke.
- Self-hosted indexing/embeddings do **not** prevent an external agent model backend from receiving retrieved source. Prefer org-approved agent backends.

## Compatibility status

| Client | Status |
|---|---|
| Protocol (Streamable HTTP) | Verified in SharedLibraryImpactPostgresIT |
| Cursor / Claude Code / Windsurf / Copilot | IMPLEMENTED_UNVERIFIED / BLOCKED without local client installs |

## Example Cursor MCP snippet

```json
{
  "mcpServers": {
    "code-context": {
      "url": "https://code-context.example/mcp",
      "headers": {
        "X-API-Key": "${CODE_CONTEXT_API_KEY}"
      }
    }
  }
}
```
