#!/usr/bin/env bash
# End-to-end producer verification without manual fixture placement into the inbox.
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd -P)"
work="$(mktemp -d)"
trap 'rm -rf -- "$work"' EXIT

tools="${CCP_SCIP_TOOL_DIR:-$root/tools/scip-java-0.14.2}"
bash "$root/scripts/ci/fetch-scip-java-tools.sh" "$tools"

repo_uuid="aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"
commit_dir="$work/src"
mkdir -p "$commit_dir/src/main/java" "$work/outbox/$repo_uuid" "$work/inbox" "$work/dependencies"
mkdir -p "$work/dependency-classes"
cat > "$work/NumberSupport.java" <<'EOF'
package fixture.library;
public class NumberSupport {
  public static String convert(Integer value) { return String.valueOf(value); }
}
EOF
javac -d "$work/dependency-classes" "$work/NumberSupport.java"
jar --create --file "$work/dependencies/number-support.jar" -C "$work/dependency-classes" .
export SCIP_DEPENDENCIES="$work/dependencies"
cat > "$commit_dir/src/main/java/RevisionMarker.java" <<'EOF'
class RevisionMarker {
  String version() { return "historicalBeacon"; }
  String convert(String raw) { return raw == null ? "" : raw.trim(); }
  String convert(Integer n) { return n == null ? "0" : fixture.library.NumberSupport.convert(n); }
}
EOF
git -C "$commit_dir" init -q
git -C "$commit_dir" config user.email "scip@example"
git -C "$commit_dir" config user.name "scip"
git -C "$commit_dir" add .
git -C "$commit_dir" commit -qm "marker"
commit="$(git -C "$commit_dir" rev-parse HEAD)"

cat > "$work/outbox/$repo_uuid/$commit.request.json" <<EOF
{"repositoryId":"$repo_uuid","commit":"$commit","scipJavaVersion":"0.14.2","producer":"EXTERNAL_CI","runner":"scripts/ci/run-isolated-scip-java.sh"}
EOF

export SCIP_REQUEST_OUTBOX="$work/outbox"
export SCIP_INBOX="$work/inbox"
export SCIP_TOOL_DIRECTORY="$tools"
export SCIP_SOURCE_ROOT="$commit_dir"
export SCIP_JAVA_FILES="src/main/java/RevisionMarker.java"
bash "$root/scripts/ci/scip-outbox-producer.sh"

test -s "$work/inbox/$repo_uuid/$commit.scip"
test -s "$work/inbox/$repo_uuid/$commit.json"
python3 - <<PY
import json,hashlib,pathlib
repo=pathlib.Path("$work/inbox/$repo_uuid")
commit="$commit"
artifact=(repo/f"{commit}.scip").read_bytes()
manifest=json.loads((repo/f"{commit}.json").read_text())
assert manifest["commit"]==commit
assert manifest["scipJavaVersion"]=="0.14.2"
assert hashlib.sha256(artifact).hexdigest()==manifest["sha256"]
assert "src/main/java/RevisionMarker.java" in manifest["blobs"]
assert len(artifact)>0
assert len(manifest["dependencyFingerprint"])==64
print("SCIP_PRODUCER_E2E_OK", manifest["sha256"], "bytes", len(artifact))
PY


# Also certify the standalone path under Bash versions that treat empty arrays as unbound.
unset SCIP_DEPENDENCIES
cat > "$commit_dir/src/main/java/RevisionMarker.java" <<'SOURCE'
class RevisionMarker { String marker() { return "classpath-free"; } }
SOURCE
git -C "$commit_dir" add .
git -C "$commit_dir" commit -qm "classpath-free marker"
no_deps_commit="$(git -C "$commit_dir" rev-parse HEAD)"
printf '{"repositoryId":"%s","commit":"%s","scipJavaVersion":"0.14.2"}\n' "$repo_uuid" "$no_deps_commit" > "$work/outbox/$repo_uuid/$no_deps_commit.request.json"
bash "$root/scripts/ci/scip-outbox-producer.sh"
test -s "$work/inbox/$repo_uuid/$no_deps_commit.scip"
python3 - "$work/inbox/$repo_uuid/$no_deps_commit.json" <<'PYTHON'
import json
import sys
with open(sys.argv[1]) as manifest:
    assert json.load(manifest)["dependencyFingerprint"] == "classpath-free"
print("SCIP_PRODUCER_CLASSPATH_FREE_OK")
PYTHON
