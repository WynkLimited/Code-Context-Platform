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

Optional:
  GIT_MIRROR_PATH
  ZOEKT_INDEX_ROOT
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

bash "$ROOT/pitr-restore-drill.sh"

if [[ -n "${GRAPHIFY_WORKSPACE_ROOT:-}" ]]; then
  test -d "$GRAPHIFY_WORKSPACE_ROOT" || { echo "GRAPHIFY_WORKSPACE_ROOT missing" >&2; exit 3; }
fi
if [[ -n "${SCIP_INBOX:-}" ]]; then
  test -d "$SCIP_INBOX" || { echo "SCIP_INBOX missing" >&2; exit 3; }
fi
echo "PASS: whole-env identity checks completed for $EXPECTED_REPO_KEY@$EXPECTED_COMMIT"
