#!/usr/bin/env python3
"""Local MCP tool round-trip latency probe (stdlib only). NOT production acceptance evidence.

Uses the same Streamable HTTP + X-API-Key handshake as scripts/examples/mcp-context.py.
Calls use safe fixture arguments; tool-level errors or incomplete results still count as
round trips but are reported separately and never as success. Auth failure aborts (exit 2).
"""

import argparse
import json
import math
import os
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

CANONICAL = ["search", "read", "symbol", "neighbors", "semantic_search",
             "history", "contract_diff", "pr_context", "incident_context", "impact"]
# Legacy names registered by CodeContextTools (McpToolConfigurationTest lists five).
LEGACY = ["search_code", "read_file", "find_symbol", "get_neighbors", "impact_analysis"]
SHA = "0" * 40


class AuthError(RuntimeError):
    pass


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None  # never forward the API key to another host


def fixture_args(repo, before=SHA, after=SHA):
    return {
        "search": {"query": "class", "repository": repo},
        "read": {"repository": repo, "path": "README.md", "startLine": 1, "endLine": 20},
        "symbol": {"symbol": "Main", "repository": repo},
        "neighbors": {"repository": repo, "symbol": "Main"},
        "semantic_search": {"query": "money conversion", "repository": repo, "limit": 3},
        "history": {"repository": repo, "limit": 5},
        "contract_diff": {"repository": repo, "beforeCommit": before or SHA, "afterCommit": after or SHA},
        "pr_context": {"repository": repo, "baseCommit": before or SHA, "headCommit": after or SHA},
        "incident_context": {"repository": repo, "service": "probe", "environment": "local",
                             "asOf": "2026-01-01T00:00:00Z"},
        "impact": {"repository": repo},
        "search_code": {"query": "class"},
        "read_file": {"repository": repo, "path": "README.md", "startLine": 1, "endLine": 20},
        "find_symbol": {"symbol": "Main", "repository": repo},
        "get_neighbors": {"repository": repo, "symbol": "Main"},
        "impact_analysis": {"contract": "probe", "repository": repo},
    }


class Client:
    def __init__(self, url, key, timeout, bearer=None):
        self.url, self.timeout, self.next_id = url, timeout, 1
        self.headers = {"Accept": "application/json, text/event-stream",
                        "Content-Type": "application/json"}
        if bearer:
            self.headers["Authorization"] = f"Bearer {bearer}"
        else:
            self.headers["X-API-Key"] = key
        self.opener = urllib.request.build_opener(NoRedirect())
        init, hdrs = self.rpc("initialize", {
            "protocolVersion": "2025-03-26", "capabilities": {},
            "clientInfo": {"name": "latency-probe", "version": "1"}})
        if "error" in init or "protocolVersion" not in init.get("result", {}):
            raise RuntimeError(f"initialize failed: {json.dumps(init)[:300]}")
        self.headers["MCP-Protocol-Version"] = init["result"]["protocolVersion"]
        if hdrs.get("Mcp-Session-Id"):
            self.headers["Mcp-Session-Id"] = hdrs["Mcp-Session-Id"]
        self.rpc("notifications/initialized", notify=True)

    def rpc(self, method, params=None, notify=False):
        msg = {"jsonrpc": "2.0", "method": method}
        if params is not None:
            msg["params"] = params
        rid = None
        if not notify:
            rid = self.next_id
            self.next_id += 1
            msg["id"] = rid
        req = urllib.request.Request(self.url, json.dumps(msg).encode(), self.headers, method="POST")
        try:
            with self.opener.open(req, timeout=self.timeout) as resp:
                if notify:
                    return None, resp.headers
                if resp.headers.get_content_type() == "text/event-stream":
                    buf = []
                    for raw in resp:
                        line = raw.decode().rstrip("\r\n")
                        if line.startswith("data:"):
                            buf.append(line[5:].lstrip(" "))
                        elif not line and buf:
                            payload = json.loads("\n".join(buf))
                            if payload.get("id") == rid:
                                return payload, resp.headers
                            buf.clear()
                    raise RuntimeError("stream closed before response")
                return json.load(resp), resp.headers
        except urllib.error.HTTPError as e:
            if e.code in (401, 403) or 300 <= e.code < 400:
                raise AuthError(f"HTTP {e.code} from MCP endpoint (auth/redirect); aborting") from None
            raise RuntimeError(f"HTTP {e.code}") from None

    def call(self, name, args):
        """Returns (ms, status, response_bytes) where status is ok | incomplete | error."""
        t0 = time.perf_counter()
        size = 0
        try:
            payload, _ = self.rpc("tools/call", {"name": name, "arguments": args})
            status = classify(payload)
            size = len(json.dumps(payload).encode())
        except AuthError:
            raise
        except Exception:  # timeout, network, HTTP 5xx, malformed body
            status = "error"
        return (time.perf_counter() - t0) * 1000.0, status, size


def classify(payload):
    if "error" in payload:
        return "error"
    result = payload.get("result", {})
    if result.get("isError"):
        return "error"
    body = result.get("structuredContent")
    if body is None:
        content = result.get("content", [])
        if len(content) != 1 or content[0].get("type") != "text":
            return "error"
        body = content[0].get("text")
    if isinstance(body, dict) and "result" in body and "status" not in body and "coverage" not in body:
        body = body["result"]
    if isinstance(body, str):
        try:
            body = json.loads(body)
        except ValueError:
            return "error"
    if isinstance(body, list):
        return "ok"
    if not isinstance(body, dict):
        return "error"
    statuses = [str(body.get(k, "")).upper() for k in ("coverage", "status", "completeness")]
    if any(s in ("FAILED", "ERROR") for s in statuses):
        return "error"
    if body.get("errors") or body.get("truncated") or any(
            marker in status for status in statuses for marker in
            ("INCOMPLETE", "PARTIAL", "UNAVAILABLE", "NOT_INDEXED", "NOT_READY", "DISABLED", "STALE", "UNKNOWN")):
        return "incomplete"
    return "ok" if any(statuses) or "results" in body else "incomplete"


def pct(sorted_vals, p):
    if not sorted_vals:
        return float("nan")
    return sorted_vals[max(0, math.ceil(p / 100 * len(sorted_vals)) - 1)]


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--url", default="http://localhost:8080/mcp", help="MCP base URL")
    ap.add_argument("--api-key", default=os.environ.get("CCP_API_KEY"),
                    help="X-API-Key (prefer env CCP_API_KEY)")
    ap.add_argument("--repositories", default="Fixture/common-library",
                    help="comma-separated owner/name list; tools rotate through it")
    ap.add_argument("-n", "--calls", type=int, default=24, help="sequential calls per canonical tool")
    ap.add_argument("--timeout", type=float, default=20.0)
    ap.add_argument("--concurrency", type=int, default=1, help="parallel workers for concurrent MCP load")
    ap.add_argument("--dry-run", action="store_true", help="print plan only; no network")
    ap.add_argument("--report", type=Path, help="write exact sample latencies, outcomes and response sizes as JSON")
    ap.add_argument("--workload", type=Path, help="JSON object mapping tool names to lists of fully scoped argument objects")
    ap.add_argument("--before-commit", default="", help="exact SHA for contract_diff/pr_context before/base")
    ap.add_argument("--after-commit", default="", help="exact SHA for contract_diff/pr_context after/head")
    ap.add_argument("--success-only-p95", action="store_true",
                    help="report HLD p95 using ok samples only (still prints all-status overall)")
    ap.add_argument("--warm-passes", type=int, default=0, help="discard first N calls per tool as cold warmup")
    a = ap.parse_args()
    repos = [r.strip() for r in a.repositories.split(",") if r.strip()]
    if not repos or a.calls < 1:
        ap.error("need at least one repository and --calls >= 1")
    if a.warm_passes < 0:
        ap.error("--warm-passes must be nonnegative")
    if not 1 <= a.concurrency <= 100:
        ap.error("--concurrency must be between 1 and 100")
    if not 0 < a.timeout <= 60:
        ap.error("--timeout must be between 0 and 60 seconds")
    if a.calls > 10000 or a.warm_passes * a.concurrency > 10000:
        ap.error("sample or warmup budget exceeded")

    if a.workload is None:
        cases = {tool: [fixture_args(repo, a.before_commit, a.after_commit)[tool] for repo in repos]
                 for tool in CANONICAL + LEGACY}
    else:
        try:
            if a.workload.stat().st_size > 1024 * 1024:
                raise ValueError("workload file exceeds one MiB")
            cases = json.loads(a.workload.read_text(encoding="utf-8"))
            if not isinstance(cases, dict) or not cases or any(
                    not isinstance(args, list) or not args or not all(isinstance(item, dict) for item in args)
                    for args in cases.values()):
                raise ValueError("provide nonempty argument-object lists by MCP tool name")
            if set(cases) - set(CANONICAL + LEGACY) or not set(cases).intersection(CANONICAL):
                raise ValueError("workload must specify at least one registered canonical tool")
        except (OSError, ValueError) as failure:
            ap.error(str(failure))
    tools = [tool for tool in CANONICAL if tool in cases]
    if a.dry_run:
        print(f"[dry-run] calls/tool={a.calls} concurrency={a.concurrency} warmup/worker/tool={a.warm_passes}")
        for tool in tools:
            print(f"  {tool} x{a.calls} ({len(cases[tool])} argument sets)")
        return 0

    bearer = os.environ.get("CCP_MCP_BEARER")
    if not a.api_key and not bearer:
        ap.error("set CCP_MCP_BEARER or CCP_API_KEY")
    if a.api_key and bearer:
        ap.error("select one MCP credential")
    try:
        from concurrent.futures import ThreadPoolExecutor
        samples = {tool: [] for tool in tools}
        sizes = {tool: [] for tool in tools}
        counts = {"ok": 0, "incomplete": 0, "error": 0}
        work = []
        for i in range(a.calls):
            offset = i % len(tools)
            work.extend((tool, cases[tool][i % len(cases[tool])]) for tool in tools[offset:] + tools[:offset])

        def execute(batch):
            worker = Client(a.url, a.api_key, a.timeout, bearer)
            for tool in dict.fromkeys(tool for tool, _ in batch):
                for j in range(a.warm_passes):
                    worker.call(tool, cases[tool][j % len(cases[tool])])
            return [(tool, worker.call(tool, args)) for tool, args in batch]

        workers = min(a.concurrency, len(work))
        with ThreadPoolExecutor(max_workers=workers) as pool:
            for batch in pool.map(execute, (work[i::workers] for i in range(workers))):
                for tool, (latency, status, size) in batch:
                    samples[tool].append((latency, status))
                    sizes[tool].append(size)
                    counts[status] += 1

        legacy = {}
        if set(LEGACY).intersection(cases):
            client = Client(a.url, a.api_key, a.timeout, bearer)
            for tool in LEGACY:
                if tool in cases:
                    _, legacy[tool], _ = client.call(tool, cases[tool][0])
    except AuthError as e:
        print(f"FAIL (auth): {e}", file=sys.stderr)
        return 2
    except Exception as e:
        print(f"FAIL: {e}", file=sys.stderr)
        return 1

    print(f"{'tool':<18}{'n':>4}{'p50':>9}{'p95':>9}{'p99':>9}{'err':>5}{'inc':>5}{'sz_p95':>9}  (ms / bytes)")
    passed = True
    for tool in tools:
        successful = sorted(ms for ms, status in samples[tool] if status == "ok")
        passed = passed and bool(successful) and pct(successful, 95) < 300
        vals = successful if a.success_only_p95 else sorted(ms for ms, _ in samples[tool])
        st = [s for _, s in samples[tool]]
        sz = sorted(sizes[tool])
        print(f"{tool:<18}{len(vals):>4}{pct(vals, 50):>9.1f}{pct(vals, 95):>9.1f}"
              f"{pct(vals, 99):>9.1f}{st.count('error'):>5}{st.count('incomplete'):>5}"
              f"{pct(sz, 95):>9.0f}")
    total = sum(counts.values())
    all_ms = sorted(ms for tool in tools for ms, _ in samples[tool])
    print(f"\noverall: calls={total} concurrency={a.concurrency} "
          f"p50={pct(all_ms, 50):.1f}ms p95={pct(all_ms, 95):.1f}ms p99={pct(all_ms, 99):.1f}ms "
          f"error_rate={counts['error'] / total:.1%} incomplete_rate={counts['incomplete'] / total:.1%}")
    print(f"Successful p95 < 300ms for each selected canonical tool: {'PASS' if passed else 'FAIL / insufficient successful samples'}")
    print("legacy presence (1 call each; 'error' includes tool-level errors, not only absence):")
    for tool, status in legacy.items():
        print(f"  {tool:<16}{status}")
    if a.report:
        report = {
            "calls": total, "concurrency": a.concurrency, "warmupPerWorkerTool": a.warm_passes,
            "successfulP95Below300MsForAllSelectedTools": passed,
            "samples": {
                tool: [{"latencyMs": latency, "outcome": outcome, "bytes": size}
                       for (latency, outcome), size in zip(samples[tool], sizes[tool], strict=True)]
                for tool in tools
            },
        }
        a.report.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print("Fixture inputs are for local or disposable runs. Representative inputs and environment evidence are required for certification.")
    return 1 if (a.success_only_p95 and not passed) or counts["error"] == total else 0


if __name__ == "__main__":
    sys.exit(main())
