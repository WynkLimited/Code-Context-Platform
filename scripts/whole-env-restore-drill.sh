#!/usr/bin/env bash
# Coordinates identity checks across PostgreSQL, Git mirrors and Zoekt after an isolated restore.
# Does not mutate production. Complements scripts/pitr-restore-drill.sh and logical restore CI.
set -euo pipefail

usage() {
  cat <<'EOF'
usage: whole-env-restore-drill.sh

Required environment:
  PITR_RESTORE_URL / or RESTORE_URL   Isolated restored PostgreSQL URI
  EXPECTED_FLYWAY
  EXPECTED_REPO_KEY
  EXPECTED_COMMIT

  GIT_MIRROR_PATH
  ZOEKT_INDEX_ROOT
  EXPECTED_GENERATION
  MCP_URL              Full MCP endpoint ending in /mcp
  MCP_BEARER or TEAM_API_KEY
  RESTORE_QUERY        Known searchable witness text

Optional:
  GRAPHIFY_WORKSPACE_ROOT
  SCIP_INBOX
  DRY_RUN=1
EOF
}

if [[ "${1:-}" == "-h" || "${1:-}" == "--help" ]]; then usage; exit 0; fi

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"
export PITR_RESTORE_URL="${PITR_RESTORE_URL:-${RESTORE_URL:?set PITR_RESTORE_URL or RESTORE_URL}}"
: "${EXPECTED_FLYWAY:?}"
: "${EXPECTED_REPO_KEY:?}"
: "${EXPECTED_COMMIT:?}"

if [[ "${DRY_RUN:-0}" == "1" ]]; then
  echo "dry-run whole-env restore drill using pitr-restore-drill.sh plus optional shard/workspace checks"
  DRY_RUN=1 bash "$ROOT/pitr-restore-drill.sh"
  exit 0
fi

: "${GIT_MIRROR_PATH:?}"
: "${ZOEKT_INDEX_ROOT:?}"
: "${EXPECTED_GENERATION:?}"
: "${MCP_URL:?}"
: "${RESTORE_QUERY:?}"
if [[ -z "${MCP_BEARER:-}" && -z "${TEAM_API_KEY:-}" ]]; then
  echo "authenticated MCP witness requires MCP_BEARER or TEAM_API_KEY" >&2
  exit 2
fi

env -u MCP_URL bash "$ROOT/pitr-restore-drill.sh"
python3 - "$ROOT" <<'PYTHON'
import json
import os
import runpy
import sys

client_class = runpy.run_path(sys.argv[1] + "/examples/mcp-context.py")["McpClient"]
client = client_class(os.environ["MCP_URL"], os.environ.get("TEAM_API_KEY"), os.environ.get("MCP_BEARER"))
repo, sha, generation = (os.environ[key] for key in ("EXPECTED_REPO_KEY", "EXPECTED_COMMIT", "EXPECTED_GENERATION"))
response = client.tool("search", {"repository": repo, "commit": sha, "query": os.environ["RESTORE_QUERY"]})
if isinstance(response, list) and len(response) == 1:
    response = json.loads(response[0])
if isinstance(response, dict) and "result" in response:
    response = response["result"]
if isinstance(response, str):
    response = json.loads(response)
if not any(row.get("repository") == repo and row.get("commit") == sha and row.get("generation") == generation
           and row.get("matches", {}).get("Files")
           for row in response.get("results", [])):
    raise SystemExit("authenticated MCP search witness missing for the restored generation")
print("authenticated MCP search witness matched")
PYTHON

if [[ -n "${GRAPHIFY_WORKSPACE_ROOT:-}" ]]; then
  test -d "$GRAPHIFY_WORKSPACE_ROOT" || { echo "GRAPHIFY_WORKSPACE_ROOT missing" >&2; exit 3; }
fi
if [[ -n "${SCIP_INBOX:-}" ]]; then
  test -d "$SCIP_INBOX" || { echo "SCIP_INBOX missing" >&2; exit 3; }
fi
echo "PASS: whole-env identity checks completed for $EXPECTED_REPO_KEY@$EXPECTED_COMMIT"
