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
  SCIP_JAVA_FILES       Space-separated relative .java paths (default: discover src/main/java/**/*.java, max 4096)
  SCIP_DEPENDENCIES    Trusted immutable compile-classpath bundle (JARs from the exact approved build)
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

for request in "${requests[@]}"; do
  repo_dir="$(dirname "$request")"
  repo_uuid="$(basename "$repo_dir")"
  commit="$(basename "$request" .request.json)"
  [[ "$repo_uuid" =~ ^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$ && "$commit" =~ ^[0-9a-f]{40}$ ]] || { echo "skip invalid commit in $request" >&2; continue; }

  files=()
  if [[ -n "${SCIP_JAVA_FILES:-}" ]]; then
    # shellcheck disable=SC2206
    read -r -a files <<< "$SCIP_JAVA_FILES"
  else
    while IFS= read -r -d '' path; do
      [[ "$path" == *.java ]] && files+=("$path")
      if (( ${#files[@]} > 4096 )); then
        echo "Java source set exceeds the runner limit" >&2
        exit 2
      fi
    done < <(git -C "$source_root" ls-tree -rz --name-only "$commit" -- src/main/java)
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

  dependency_fingerprint="classpath-free"
  if [[ -n "${SCIP_DEPENDENCIES:-}" ]]; then
    dependency_fingerprint="$(python3 - "$SCIP_DEPENDENCIES" <<'PYTHON'
import hashlib
import sys
from pathlib import Path

root = Path(sys.argv[1]).resolve(strict=True)
entries = sorted(root.iterdir())
if not entries or len(entries) > 512:
    raise SystemExit("expected between 1 and 512 compile dependencies")
total = 0
digest = hashlib.sha256()
for item in entries:
    if item.is_symlink() or not item.is_file() or not item.name.endswith(".jar") or ":" in item.name or "\n" in item.name:
        raise SystemExit("invalid dependency bundle member")
    total += item.stat().st_size
    if total > 1024 * 1024 * 1024:
        raise SystemExit("dependency bundle exceeds one GiB")
    with item.open("rb") as stream:
        digest.update(hashlib.file_digest(stream, "sha256").digest())
print(digest.hexdigest())
PYTHON
)"
  fi

  tmp="$(mktemp)"
  set +e
  (
    cd "$source_root"
    bash "$runner" "$tools" "$tmp" "${files[@]}"
  )
  status=$?
  set -e
  if [[ "$status" != 0 || ! -s "$tmp" ]]; then
    echo "producer failed for $repo_uuid@$commit (exit=$status)" >&2
    rm -f "$tmp"
    exit 1
  fi
  artifact_temp="$(mktemp "$dest_dir/.artifact-XXXXXX")"
  mv "$tmp" "$artifact_temp"
  sha="$(digest_cmd "$artifact_temp")"

  manifest_temp="$(mktemp "$dest_dir/.manifest-XXXXXX")"
  python3 - "$manifest_temp" "$commit" "$sha" "$dependency_fingerprint" "$source_root" "${files[@]}" <<'PYTHON'
import json
import subprocess
import sys
from pathlib import Path

manifest, commit, digest, deps, source, *files = sys.argv[1:]
root = Path(source)
blobs = {}
for path in files:
    candidate = root / path
    if candidate.is_symlink() or not candidate.resolve().is_relative_to(root):
        raise SystemExit("invalid source path")
    blob = subprocess.check_output(["git", "rev-parse", f"{commit}:{path}"], cwd=root, text=True).strip()
    actual = subprocess.check_output(["git", "hash-object", "--no-filters", "--", path], cwd=root, text=True).strip()
    if blob != actual:
        raise SystemExit("source bytes do not match the requested Git object")
    blobs[path] = blob
data = dict(commit=commit, scipJavaVersion="0.14.2", sha256=digest, blobs=blobs,
            producer="scip-outbox-producer", moduleIdentity="source-checkout", dependencyFingerprint=deps,
            compilerVersion="temurin-21", indexerVersion="scip-java-0.14.2")
Path(manifest).write_text(json.dumps(data) + "\n", encoding="utf-8")
PYTHON
  chmod 0644 "$artifact_temp" "$manifest_temp"
  mv -f "$artifact_temp" "$artifact"
  mv -f "$manifest_temp" "$manifest"
  echo "published inbox artifact $artifact sha256=$sha deps=$dependency_fingerprint"
done
