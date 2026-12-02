#!/usr/bin/env bash
# Verify digest-pinned scip-java 0.14.2 jars for the isolated producer.
# Default tree: tools/scip-java-0.14.2 (committed digests; see scripts/ci/generate-scip-java.sh).
set -euo pipefail
dest="${1:-tools/scip-java-0.14.2}"
mkdir -p "$dest"
cd "$dest"
if [[ ! -f scip-javac-0.14.2.jar || ! -f scip-shared-0.14.2.jar || ! -f scip-java-bindings-0.10.0.jar || ! -f protobuf-java-4.34.1.jar ]]; then
  echo "SCIP tool jars missing in $dest; provision the four digests listed in scripts/ci/generate-scip-java.sh" >&2
  exit 2
fi
digest_of() {
  local file="$1"
  if [[ "$(uname -s)" == "Darwin" ]]; then
    shasum -a 256 "$file" | awk '{print $1}'
  elif command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$file" | awk '{print $1}'
  else
    shasum -a 256 "$file" | awk '{print $1}'
  fi
}
verify_digest() {
  local expected="$1" file="$2" actual
  actual="$(digest_of "$file")"
  [[ "$actual" == "$expected" ]] || { echo "digest mismatch for $file: got $actual want $expected" >&2; exit 1; }
}
verify_digest 1c7ad1c8361f6ea9f9758e4b55decd4869b0ac7bb8610127aca045173ff590ef scip-javac-0.14.2.jar
verify_digest 8c58e069af784b178347849f9b0e127781d9070210201ac6617947ace4f895be scip-shared-0.14.2.jar
verify_digest fd3c27dabf59eab60be774ba228d38d94e01379c0790a8a66916d9ca5e8568d8 scip-java-bindings-0.10.0.jar
verify_digest ae0459030b54a6f3058ad349aa01fc2edcbb2d4a84b73699675bbd125df2e96d protobuf-java-4.34.1.jar
echo "SCIP tools verified in $dest"
