#!/usr/bin/env bash
# Run in the trusted build environment. Inputs must be checked-out at the target commit.
set -euo pipefail
if [[ $# -lt 3 ]]; then
  echo "usage: generate-scip-java.sh TOOL_DIRECTORY OUTPUT_SCIP RELATIVE_JAVA_FILE..." >&2
  exit 2
fi
tool_dir="$(cd "$1" && pwd)"
output="$2"
shift 2
(
  cd "$tool_dir"
  if command -v sha256sum >/dev/null 2>&1; then
    checksum=(sha256sum -c)
  else
    checksum=(shasum -a 256 -c)
  fi
  "${checksum[@]}" <<'DIGESTS'
1c7ad1c8361f6ea9f9758e4b55decd4869b0ac7bb8610127aca045173ff590ef  scip-javac-0.14.2.jar
8c58e069af784b178347849f9b0e127781d9070210201ac6617947ace4f895be  scip-shared-0.14.2.jar
fd3c27dabf59eab60be774ba228d38d94e01379c0790a8a66916d9ca5e8568d8  scip-java-bindings-0.10.0.jar
ae0459030b54a6f3058ad349aa01fc2edcbb2d4a84b73699675bbd125df2e96d  protobuf-java-4.34.1.jar
DIGESTS
)
for source in "$@"; do
  [[ "$source" == *.java && "$source" != /* && "/$source/" != *"/../"* && -f "$source" ]] || exit 2
done
work="$(mktemp -d)"
trap 'rm -rf -- "$work"' EXIT
mkdir "$work/classes" "$work/shards"
classpath="$tool_dir/scip-javac-0.14.2.jar:$tool_dir/scip-shared-0.14.2.jar:$tool_dir/scip-java-bindings-0.10.0.jar:$tool_dir/protobuf-java-4.34.1.jar"
if [[ -n "${CCP_SCIP_DEPENDENCY_CLASSPATH:-}" ]]; then
  classpath="$classpath:$CCP_SCIP_DEPENDENCY_CLASSPATH"
fi
"${JAVA_HOME:?Java 21 is required}/bin/javac" -proc:none -encoding UTF-8 \
  -J--add-exports=jdk.compiler/com.sun.tools.javac.model=ALL-UNNAMED \
  -J--add-exports=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED \
  -J--add-exports=jdk.compiler/com.sun.tools.javac.tree=ALL-UNNAMED \
  -J--add-exports=jdk.compiler/com.sun.tools.javac.util=ALL-UNNAMED \
  -J--add-exports=jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED \
  -classpath "$classpath" -d "$work/classes" \
  "-Xplugin:scip -sourceroot:$PWD -targetroot:$work/shards" "${@/#/./}"
# scip-javac shards contain the repeated documents field of the same Index protobuf.
find "$work/shards" -type f -name '*.scip' -print0 | sort -z | xargs -0 cat > "$output"
test -s "$output"
