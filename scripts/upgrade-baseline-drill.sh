#!/usr/bin/env bash
# Disposable Flyway upgrade drill: migrate an isolated schema from a supported baseline dump to HEAD.
# Never targets production. Requires operator-supplied baseline SQL and an isolated database.
set -euo pipefail

usage() {
  cat <<'EOF'
usage: upgrade-baseline-drill.sh

Required environment:
  UPGRADE_JDBC_URL       Isolated JDBC URL whose database name ends in _test
  UPGRADE_DB_USER
  UPGRADE_DB_PASSWORD
  BASELINE_SQL           Path to SQL dump representing an approved supported baseline
  EXPECTED_FLYWAY_HEAD   Expected highest Flyway version after migrate (e.g. 32)

Optional:
  FLYWAY_SCHEMAS         Schema name (default: upgrade_drill)
  EXECUTE_UPGRADE_DRILL=1 Required to restore and migrate a fresh disposable schema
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
[[ "$SCHEMA" =~ ^[a-z][a-z0-9_]{0,62}$ && "$SCHEMA" != public && "$SCHEMA" != pg_* ]] || { echo "invalid isolated schema" >&2; exit 2; }
[[ "$EXPECTED_FLYWAY_HEAD" =~ ^[1-9][0-9]*$ ]] || { echo "invalid migration head" >&2; exit 2; }
# Both clients must resolve the same database and schema. Credentials and arbitrary driver options
# in the URL would undermine that property and can leak in process listings.
[[ "$UPGRADE_JDBC_URL" =~ ^jdbc:postgresql://[a-zA-Z0-9.:-]+/[a-zA-Z0-9_]+_test$ ]] || { echo "expected a dedicated _test database URL" >&2; exit 2; }
if [[ "${DRY_RUN:-0}" == "1" ]]; then
  echo "dry-run restore baseline, verify applied migrations, migrate and validate schema=$SCHEMA head=$EXPECTED_FLYWAY_HEAD"
  exit 0
fi
[[ "${EXECUTE_UPGRADE_DRILL:-0}" == 1 ]] || { echo "execution requires EXECUTE_UPGRADE_DRILL=1" >&2; exit 2; }
command -v psql >/dev/null
command -v flyway >/dev/null
export PGUSER="$UPGRADE_DB_USER" PGPASSWORD="$UPGRADE_DB_PASSWORD"
export PGOPTIONS="-c search_path=$SCHEMA,public -c lock_timeout=10s -c statement_timeout=10min"
db=(psql -X --no-password --set=ON_ERROR_STOP=1 --dbname="${UPGRADE_JDBC_URL#jdbc:}")
actual="$("${db[@]}" -Atc 'SELECT current_database()')"
[[ "$actual" == "${UPGRADE_JDBC_URL##*/}" ]] || { echo "unexpected database" >&2; exit 2; }
# CREATE (without IF NOT EXISTS) serializes competing drills and prevents baseline overwrite.
"${db[@]}" -c "CREATE SCHEMA $SCHEMA"
"${db[@]}" --single-transaction --file="$BASELINE_SQL"
baseline="$("${db[@]}" -Atc "SELECT version FROM $SCHEMA.flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1")"
[[ "$baseline" =~ ^[1-9][0-9]*$ && "$baseline" -lt "$EXPECTED_FLYWAY_HEAD" ]] || { echo "expected a populated older baseline" >&2; exit 3; }
root="$(cd "$(dirname "$0")/.." && pwd -P)"
export FLYWAY_URL="$UPGRADE_JDBC_URL" FLYWAY_USER="$PGUSER" FLYWAY_PASSWORD="$PGPASSWORD"
export FLYWAY_DEFAULT_SCHEMA="$SCHEMA" FLYWAY_SCHEMAS="$SCHEMA" FLYWAY_CLEAN_DISABLED=true
flyway -locations="filesystem:$root/src/main/resources/db/migration" "-placeholders.vectorDimensions=${EMBEDDING_DIMENSIONS:-1024}" migrate validate
actual_head="$("${db[@]}" -Atc "SELECT version FROM $SCHEMA.flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1")"
[[ "$actual_head" == "$EXPECTED_FLYWAY_HEAD" ]] || { echo "unexpected migration head" >&2; exit 3; }
echo "Verified upgrade in $SCHEMA from V$baseline to V$actual_head"
