#!/usr/bin/env bash
# Local/disposable fault-injection helper for DB/Zoekt/disk scenarios and the runnable overload probe.
# Not a substitute for authorized staging topology drills (CCP-22 C/D).
set -euo pipefail

usage() {
  cat <<'EOF'
usage: fault-drill-local.sh <db-unreachable|zoekt-unreachable|disk-pressure|overload-probe> [--dry-run]

Environment:
  MCP_URL / CCP_API_KEY   For overload-probe mode (uses mcp-tool-latency-probe.py)
  The DB, Zoekt and disk scenarios print the required observations in --dry-run mode.
EOF
}

mode="${1:-}"
shift || true
dry=0
[[ "${1:-}" == "--dry-run" ]] && dry=1
case "$mode" in
  -h|--help|"") usage; exit 0 ;;
esac

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"

case "$mode" in
  db-unreachable)
    echo "Plan: stop or firewall the disposable PostgreSQL connection; assert MCP returns UNAVAILABLE/FAILED without stale COMPLETE publication."
    [[ "$dry" == 1 ]] && exit 0
    echo "Fault injection and recovery evidence must be collected in the disposable environment." >&2
    exit 2
    ;;
  zoekt-unreachable)
    echo "Plan: block the disposable Zoekt connection; assert search PARTIAL/FAILED and ccp_dependency_failures_total{dependency=\"zoekt\"} increments."
    [[ "$dry" == 1 ]] && exit 0
    echo "Fault injection and recovery evidence must be collected in the disposable environment." >&2
    exit 2
    ;;
  disk-pressure)
    echo "Plan: fill disposable volume under REPOSITORY_ROOT/ZOEKT_INDEX_ROOT; assert indexing fails closed and cleanup FAILED is metered."
    [[ "$dry" == 1 ]] && exit 0
    echo "Fault injection and recovery evidence must be collected in the disposable environment." >&2
    exit 2
    ;;
  overload-probe)
    echo "Plan: run mcp-tool-latency-probe.py with elevated concurrency against disposable MCP."
    [[ "$dry" == 1 ]] && { echo "dry-run ok"; exit 0; }
    exec python3 "$ROOT/mcp-tool-latency-probe.py" --concurrency "${CONCURRENCY:-4}" -n "${CALLS:-8}" "$@"
    ;;
  *)
    usage
    exit 2
    ;;
esac
