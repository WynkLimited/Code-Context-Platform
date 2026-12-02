# MCP integration guide

## Endpoint

- Protocol: Streamable HTTP MCP (`spring.ai.mcp.server.protocol=STREAMABLE`)
- Path: `/mcp` (configurable via `spring.ai.mcp.server.streamable-http.mcp-endpoint`)
- Auth: `X-API-Key: <team-api-key>`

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
| `search`, `read`, `symbol`, `neighbors` | Repository and optional exact `commit`. Omitting the commit selects the published default branch. |
| `semantic_search` | The legacy result format accepts an optional `commit` alongside a repository. |
| `history` | Bounded first-parent Git history with commit IDs, authors, timestamps and subjects. |
| `contract_diff` | Required exact `beforeCommit` and `afterCommit`, extractor coverage and paginated compatibility changes. |
| `impact` | Existing published default-branch contract and consumer impact analysis. |
| `pr_context` | Caller-supplied exact `baseCommit` and `headCommit`, Git merge-base evidence, paginated indexed file changes, definitions in changed files and contract comparison. |

For review, queue the base and head commits, then invoke `pr_context` with those SHAs. If it returns `MERGE_BASE_NOT_INDEXED`, queue the reported merge base and repeat. The tool reports when comparison evidence is incomplete, including multiple merge bases and missing PR-specific dependent coverage. The caller supplies PR identity and performs review reasoning.

## Executable agent examples

Set `CCP_EXAMPLE_API_KEY` to the team key for your endpoint. The writing example searches the default branch. The review example compares already indexed commits and returns evidence for the review agent.

```sh
python3 scripts/examples/mcp-context.py writing owner/repository 'regex:class Order'
python3 scripts/examples/mcp-context.py review owner/repository "$BASE_SHA" "$HEAD_SHA"
```

Pass `--url` before the mode to use a different endpoint. A review-agent migration can bind its Git or provider PR IDs to the exact commit inputs and consume the returned file, definition and contract evidence. Keep the agent's existing review decisions and recover missing evidence using the provider's PR context.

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
