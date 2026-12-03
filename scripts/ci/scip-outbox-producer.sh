#!/usr/bin/env bash
# Locally executable EXTERNAL_CI producer: outbox request → isolated scip-java → inbox artifact.
# The platform service never runs this; operators or CI workers invoke it against mounted volumes.
set -euo pipefail

usage() {
  cat <<'EOF'
usage: scip-outbox-producer.sh

Required environment:
  SCIP_REQUEST_OUTBOX   Directory of <repoUuid>/<commit>.request.json descriptors
  SCIP_INBOX            Trusted inbox root for <repoUuid>/<commit>.{scip,json}
  SCIP_TOOL_DIRECTORY   Directory with digest-pinned scip-java 0.14.2 jars
  SCIP_SOURCE_ROOT      Checked-out repository root at the requested commit

Optional:
  SCIP_JAVA_FILES       Space-separated relative .java paths (default: discover src/main/java/**/*.java, max 64)
  SCIP_MAVEN_LOCAL_REPO Local Maven repository for dependency resolution (default: \$HOME/.m2/repository)
  DRY_RUN=1             Print planned actions without executing the indexer
EOF
}

if [[ "${1:-}" == "-h" || "${1:-}" == "--help" ]]; then usage; exit 0; fi
: "${SCIP_REQUEST_OUTBOX:?}"
: "${SCIP_INBOX:?}"
: "${SCIP_TOOL_DIRECTORY:?}"
: "${SCIP_SOURCE_ROOT:?}"

outbox="$(cd "$SCIP_REQUEST_OUTBOX" && pwd -P)"
inbox="$(cd "$SCIP_INBOX" && pwd -P)"
tools="$(cd "$SCIP_TOOL_DIRECTORY" && pwd -P)"
source_root="$(cd "$SCIP_SOURCE_ROOT" && pwd -P)"
runner="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)/run-isolated-scip-java.sh"
[[ -x "$runner" || -f "$runner" ]] || { echo "missing $runner" >&2; exit 2; }

shopt -s nullglob
requests=("$outbox"/*/*.request.json)
if [[ ${#requests[@]} -eq 0 ]]; then
  echo "no SCIP generation requests in $outbox"
  exit 0
fi

digest_cmd() {
  if command -v sha256sum >/dev/null 2>&1; then sha256sum "$1" | awk '{print $1}'
  else shasum -a 256 "$1" | awk '{print $1}'
  fi
}

blob_sha() {
  local path="$1"
  git -C "$source_root" rev-parse "HEAD:$path"
}

for request in "${requests[@]}"; do
  repo_dir="$(dirname "$request")"
  repo_uuid="$(basename "$repo_dir")"
  commit="$(basename "$request" .request.json)"
  [[ "$commit" =~ ^[0-9a-f]{40}$ ]] || { echo "skip invalid commit in $request" >&2; continue; }

  files=()
  if [[ -n "${SCIP_JAVA_FILES:-}" ]]; then
    # shellcheck disable=SC2206
    files=($SCIP_JAVA_FILES)
  else
    while IFS= read -r line; do
      [[ -n "$line" ]] && files+=("$line")
    done < <(cd "$source_root" && find src/main/java -type f -name '*.java' 2>/dev/null | head -64)
  fi
  if [[ ${#files[@]} -eq 0 ]]; then
    echo "no java sources for $repo_uuid@$commit" >&2
    continue
  fi

  dest_dir="$inbox/$repo_uuid"
  mkdir -p "$dest_dir"
  artifact="$dest_dir/$commit.scip"
  manifest="$dest_dir/$commit.json"

  if [[ "${DRY_RUN:-0}" == "1" ]]; then
    echo "would produce $artifact from ${files[*]} using $runner"
    continue
  fi

  head_sha="$(git -C "$source_root" rev-parse HEAD)"
  if [[ "$head_sha" != "$commit" ]]; then
    # Shared outbox volumes hold requests for many repositories; skip non-matching checkouts.
    echo "skip $repo_uuid@$commit (SCIP_SOURCE_ROOT HEAD $head_sha)" >&2
    continue
  fi

  module_identity="unresolved"
  dependency_fingerprint="classpath-free"
  classpath_export=""
  if [[ -f "$source_root/pom.xml" ]] && command -v mvn >/dev/null 2>&1; then
    local_repo="${SCIP_MAVEN_LOCAL_REPO:-$HOME/.m2/repository}"
    cp_file="$(mktemp)"
    deps_file="$(mktemp)"
    set +e
    (
      cd "$source_root"
      mvn -B -q -DskipTests \
        -Dmaven.repo.local="$local_repo" \
        org.apache.maven.plugins:maven-dependency-plugin:3.6.1:build-classpath \
        -Dmdep.outputFile="$cp_file" \
        -Dmdep.pathSeparator=: \
        org.apache.maven.plugins:maven-dependency-plugin:3.6.1:list \
        -DincludeScope=compile \
        -DoutputFile="$deps_file" \
        -DoutputAbsoluteArtifactFilename=true
    )
    mvn_status=$?
    set -e
    if [[ $mvn_status -eq 0 && -s "$cp_file" ]]; then
      classpath_export="$(tr -d '\n' < "$cp_file")"
      module_identity="$(python3 - <<'PY' "$source_root/pom.xml"
import re,sys
text=open(sys.argv[1],encoding='utf-8').read()
def tag(name):
    m=re.search(rf'<{name}>([^<]+)</{name}>', text)
    return m.group(1).strip() if m else ''
print(':'.join(x for x in (tag('groupId'),tag('artifactId'),tag('version')) if x) or 'maven-module')
PY
)"
      dependency_fingerprint="$(python3 - <<'PY' "$deps_file" "$commit"
import hashlib,re,sys
path,commit=sys.argv[1],sys.argv[2]
rows=[]
for line in open(path,encoding='utf-8'):
    line=line.strip()
    if not line or line.startswith('The following') or line.startswith(' ')==False and ':' not in line:
        # dependency:list lines look like: group:artifact:jar:version:scope
        pass
    m=re.match(r'^([\w.-]+):([\w.-]+):([\w.-]+):([^:\s]+)(?::(\w+))?$', line)
    if not m:
        m=re.search(r'([\w.-]+):([\w.-]+):([\w.-]+):([^:\s]+)(?::(\w+))?', line)
    if m:
        rows.append(':'.join(m.group(i) for i in range(1,5)))
rows=sorted(set(rows))
h=hashlib.sha256()
h.update(commit.encode())
for row in rows:
    h.update(b'\n'); h.update(row.encode())
print(h.hexdigest() if rows else 'classpath-free')
PY
)"
      export CCP_SCIP_DEPENDENCY_CLASSPATH="$classpath_export"
    fi
    rm -f "$cp_file" "$deps_file"
  fi

  tmp="$(mktemp)"
  set +e
  (
    cd "$source_root"
    bash "$runner" "$tools" "$tmp" "${files[@]}"
  )
  status=$?
  set -e
  if [[ ! -s "$tmp" ]]; then
    echo "producer failed for $repo_uuid@$commit (exit=$status)" >&2
    rm -f "$tmp"
    exit "${status:-1}"
  fi
  cp "$tmp" "$artifact"
  rm -f "$tmp"
  sha="$(digest_cmd "$artifact")"

  blobs_json="{"
  first=1
  for path in "${files[@]}"; do
    blob="$(blob_sha "$path")"
    if [[ $first -eq 0 ]]; then blobs_json+=","; fi
    first=0
    blobs_json+=$(printf '"%s":"%s"' "$path" "$blob")
  done
  blobs_json+="}"

  cat > "$manifest" <<EOF
{"commit":"$commit","scipJavaVersion":"0.14.2","sha256":"$sha","blobs":$blobs_json,"producer":"scip-outbox-producer","moduleIdentity":"$module_identity","dependencyFingerprint":"$dependency_fingerprint","compilerVersion":"temurin-21","indexerVersion":"scip-java-0.14.2"}
EOF
  echo "published inbox artifact $artifact sha256=$sha module=$module_identity deps=$dependency_fingerprint"
done
