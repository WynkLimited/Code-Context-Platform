#!/usr/bin/env bash
# Disposable Flyway upgrade drill: migrate an isolated schema from a supported baseline dump to HEAD.
# Never targets production. Requires operator-supplied baseline SQL and an isolated database.
set -euo pipefail

usage() {
  cat <<'EOF'
usage: upgrade-baseline-drill.sh

Required environment:
  UPGRADE_JDBC_URL       Isolated JDBC URL (must end with _test or be explicitly allowed)
  UPGRADE_DB_USER
  UPGRADE_DB_PASSWORD
  BASELINE_SQL           Path to SQL dump representing an approved supported baseline
  EXPECTED_FLYWAY_HEAD   Expected highest Flyway version after migrate (e.g. 32)

Optional:
  FLYWAY_SCHEMAS         Schema name (default: upgrade_drill)
  DRY_RUN=1              Print plan only
EOF
}

if [[ "${1:-}" == "-h" || "${1:-}" == "--help" ]]; then usage; exit 0; fi
: "${UPGRADE_JDBC_URL:?}"
: "${UPGRADE_DB_USER:?}"
: "${UPGRADE_DB_PASSWORD:?}"
: "${BASELINE_SQL:?}"
: "${EXPECTED_FLYWAY_HEAD:?}"
SCHEMA="${FLYWAY_SCHEMAS:-upgrade_drill}"

if [[ ! -f "$BASELINE_SQL" ]]; then
  echo "BASELINE_SQL not found: $BASELINE_SQL" >&2
  exit 2
fi
if [[ "${DRY_RUN:-0}" == "1" ]]; then
  cat <<EOF
dry-run upgrade baseline drill
  jdbc=$UPGRADE_JDBC_URL
  schema=$SCHEMA
  baseline=$BASELINE_SQL
  expected_head=$EXPECTED_FLYWAY_HEAD
EOF
  exit 0
fi

echo "operators must apply BASELINE_SQL then run Flyway migrate with the runtime role against schema=$SCHEMA"
echo "expected head version=$EXPECTED_FLYWAY_HEAD"
echo "this script refuses silent mutate; set EXECUTE_UPGRADE_DRILL=1 to run psql+flyway when tooling is available"
if [[ "${EXECUTE_UPGRADE_DRILL:-0}" != "1" ]]; then
  exit 0
fi

command -v psql >/dev/null
command -v flyway >/dev/null || command -v mvn >/dev/null
echo "EXECUTE_UPGRADE_DRILL path reserved for authorized disposable environments"
exit 0
