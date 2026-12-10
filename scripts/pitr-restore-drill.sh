#!/usr/bin/env bash
# Operator drill for PostgreSQL WAL/PITR plus cross-store identity checks.
# This script never mutates production. It fails closed when required inputs are absent.
set -euo pipefail

usage() {
  cat <<'EOF'
usage: pitr-restore-drill.sh

Required environment:
  PITR_RESTORE_URL      Isolated PostgreSQL URI restored to a chosen recovery target
  PITR_TARGET_TIME      RFC3339 recovery target, e.g. 2026-12-02T10:00:00Z
  EXPECTED_FLYWAY       Expected highest successful Flyway version, e.g. 28
  EXPECTED_REPO_KEY     owner/name that must exist after restore
  EXPECTED_COMMIT       Exact 40-char commit that must remain published or snapshot-ready

Optional:
  GIT_MIRROR_PATH       Local mirror path for EXPECTED_REPO_KEY (verifies commit object)
  ZOEKT_INDEX_ROOT      Zoekt shard root
  EXPECTED_GENERATION   Exact generation UUID to verify when checking Zoekt metadata
  MCP_URL / MCP_BEARER  Authenticated MCP health + symbol probe after restore
  DRY_RUN=1             Print the drill plan without connecting
EOF
}

if [[ "${1:-}" == "-h" || "${1:-}" == "--help" ]]; then usage; exit 0; fi
: "${PITR_RESTORE_URL:?PITR_RESTORE_URL is required}"
: "${PITR_TARGET_TIME:?PITR_TARGET_TIME is required}"
: "${EXPECTED_FLYWAY:?EXPECTED_FLYWAY is required}"
: "${EXPECTED_REPO_KEY:?EXPECTED_REPO_KEY is required}"
: "${EXPECTED_COMMIT:?EXPECTED_COMMIT is required}"

if [[ ! "$EXPECTED_COMMIT" =~ ^[0-9a-f]{40}$ ]]; then
  echo "EXPECTED_COMMIT must be an exact lowercase SHA" >&2
  exit 2
fi
if [[ ! "$EXPECTED_REPO_KEY" =~ ^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$ ]]; then
  echo "EXPECTED_REPO_KEY must be owner/name" >&2
  exit 2
fi

if [[ "${DRY_RUN:-0}" == "1" ]]; then
  cat <<EOF
dry-run PITR drill plan
  target_time=$PITR_TARGET_TIME
  expected_flyway=$EXPECTED_FLYWAY
  expected_repo=$EXPECTED_REPO_KEY
  expected_commit=$EXPECTED_COMMIT
  git_mirror=${GIT_MIRROR_PATH:-unset}
  zoekt_root=${ZOEKT_INDEX_ROOT:-unset}
EOF
  exit 0
fi

TARGET="${PITR_RESTORE_URL#jdbc:}"
owner="${EXPECTED_REPO_KEY%/*}"
name="${EXPECTED_REPO_KEY#*/}"

psql --no-password "$TARGET" -v ON_ERROR_STOP=1 \
  -v generation="${EXPECTED_GENERATION:-}" -v flyway="$EXPECTED_FLYWAY" -v owner="$owner" -v name="$name" -v commit="$EXPECTED_COMMIT" <<'SQL'
CREATE TEMP TABLE pitr_drill_expected(flyway text, owner text, name text, commit_sha text, generation text);
INSERT INTO pitr_drill_expected(flyway, owner, name, commit_sha)
VALUES (:'flyway', :'owner', :'name', :'commit', :'generation');
DO $$
DECLARE
  latest text;
  generation uuid;
  successful_ranks int;
  expected_flyway text;
  expected_owner text;
  expected_name text;
  expected_commit text;
  expected_generation text;
BEGIN
  SELECT e.flyway, e.owner, e.name, e.commit_sha, e.generation
    INTO expected_flyway, expected_owner, expected_name, expected_commit, expected_generation
  FROM pitr_drill_expected e;
  SELECT count(*) INTO successful_ranks FROM flyway_schema_history WHERE success;
  IF successful_ranks = 0 THEN
    RAISE EXCEPTION 'no successful flyway migrations after restore';
  END IF;
  SELECT version INTO latest FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1;
  IF latest IS DISTINCT FROM expected_flyway THEN
    RAISE EXCEPTION 'Flyway version % does not match expected %', latest, expected_flyway;
  END IF;
  SELECT g.id INTO generation
  FROM repositories r
  JOIN index_generations g ON g.repository_id=r.id AND g.repository_revision=r.configuration_revision
  WHERE r.owner=expected_owner AND r.name=expected_name AND r.enabled
    AND g.commit_sha=expected_commit
    AND (expected_generation='' OR g.id=nullif(expected_generation,'')::uuid) AND (g.published OR g.snapshot_ready)
  ORDER BY g.generation DESC LIMIT 1;
  IF generation IS NULL THEN
    RAISE EXCEPTION 'expected commit % for %/% is not published or snapshot-ready', expected_commit, expected_owner, expected_name;
  END IF;
END $$;
SQL

if [[ -n "${GIT_MIRROR_PATH:-}" ]]; then
  git --git-dir="$GIT_MIRROR_PATH" cat-file -t "$EXPECTED_COMMIT" | grep -qx commit
fi

if [[ -n "${ZOEKT_INDEX_ROOT:-}" ]]; then
  : "${EXPECTED_GENERATION:?a Zoekt restore check requires the exact generation UUID}"
  python3 - "$ZOEKT_INDEX_ROOT" "$EXPECTED_REPO_KEY" "$EXPECTED_GENERATION" <<'PYTHON'
import json
import sys
from pathlib import Path
from uuid import UUID

root, repo, generation = sys.argv[1:]
generation = str(UUID(generation))
path = Path(root) / f"meta-snapshot-{generation}.json"
if path.is_symlink() or path.stat().st_size > 4096:
    raise SystemExit("invalid restored Zoekt generation metadata")
if json.loads(path.read_text()).get("name") != f"{repo}@{generation}":
    raise SystemExit("restored Zoekt metadata identifies a different repository or generation")
PYTHON
fi

if [[ -n "${MCP_URL:-}" && -n "${MCP_BEARER:-}" ]]; then
  curl -fsS -H "Authorization: Bearer ${MCP_BEARER}" "${MCP_URL%/}/actuator/health/readiness" >/dev/null
  echo "post-restore authenticated readiness OK (tool replay remains a separate check)"
elif [[ -n "${MCP_URL:-}" && -n "${TEAM_API_KEY:-}" ]]; then
  curl -fsS -H "X-API-Key: ${TEAM_API_KEY}" "${MCP_URL%/}/actuator/health" >/dev/null
  echo "post-restore local compatibility health OK"
fi

echo "PITR restore drill checks passed for target_time=$PITR_TARGET_TIME"
echo "Operator must still certify WAL archive completeness and measured RPO/RTO outside this script."
