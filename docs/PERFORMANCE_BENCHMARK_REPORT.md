# Performance benchmark report

**Status: fixture-scale baseline only — NOT production-scale certification.**

Host: Darwin ARM, ~16 GiB RAM (below documented ≥32 GiB pilot class). Stack: disposable `docker compose` app + postgres + zoekt; host Ollama `qwen3-embedding:0.6b`. Repositories: `fixtures/repo-{library,orders,ledger}`.

## HLD targets

| Target | Result on this fixture run |
|---|---|
| Push→text-searchable p95 ≤ 60 s | Three fixture index jobs SUCCEEDED in **8.2 s** wall (queue + index); not production corpus |
| Bounded MCP p95 ≤ 300 ms | Sequential overall p95 **60.9 ms**. Concurrent (4) overall p95 **113.4 ms**. Success-only SLO acceptance pending. |

## MCP tool latency (`scripts/mcp-tool-latency-probe.py`)

### Sequential (`-n 24`, 3 repos)

| tool | p50 ms | p95 ms | p99 ms | err | incomplete | resp size p95 B |
|---|---:|---:|---:|---:|---:|---:|
| search | 9.7 | 23.5 | 255.0 | 0 | 0 | 3297 |
| read | 7.3 | 10.6 | 11.7 | 24 | 0 | 132 |
| symbol | 6.1 | 7.7 | 7.8 | 0 | 24 | 300 |
| neighbors | 5.7 | 9.5 | 11.2 | 0 | 24 | 300 |
| semantic_search | 59.4 | 130.7 | 174.5 | 0 | 0 | 2198 |
| history | 6.3 | 9.4 | 10.0 | 0 | 0 | 432 |
| contract_diff | 4.9 | 6.7 | 7.3 | 24 | 0 | 142 |
| pr_context | 4.4 | 5.8 | 6.7 | 24 | 0 | 142 |
| incident_context | 5.9 | 9.5 | 16.6 | 0 | 24 | 421 |
| impact | 9.1 | 14.4 | 55.6 | 0 | 24 | 4867 |

Overall: 240 calls, error_rate 30.0%, incomplete_rate 40.0% (fixture argument gaps: missing `README.md`, zero SHA commits, empty symbol/incident windows — tool-level, not transport failures).

### Concurrent (`-n 12`, `--concurrency 4`)

Overall p50 **10.5 ms**, p95 **113.4 ms**, p99 **129.7 ms**; same error/incomplete pattern.

Legacy presence: `search_code`/`find_symbol`/`get_neighbors` ok; `read_file` error (path); `impact_analysis` incomplete.

## Indexing

| Measurement | Value |
|---|---|
| Initial 3-repo index (enqueue→SUCCEEDED) | 8.19 s |
| Unchanged library reindex #1 | 1.551 s |
| Unchanged library reindex #2 | 1.022 s |

Analyzer invocation counts / SCIP producer CPU are covered by integration tests and `verify-scip-producer-e2e.sh`, not extrapolated here.

## Resources (one-shot during idle after index)

| container | CPU % | memory |
|---|---:|---|
| app | 0.93 | 476 MiB |
| postgres | 0.55 | 55 MiB |
| zoekt | 0.00 | 28 MiB |

## Remaining operator certification

Representative 4–10 repo pilot on ≥32 GiB non-prod hardware, push→searchable p95 under load, and production-scale concurrent MCP remain in `docs/OPERATOR_CERTIFICATION_HANDOVER.md` §5. Do not claim production readiness from these fixture numbers.
