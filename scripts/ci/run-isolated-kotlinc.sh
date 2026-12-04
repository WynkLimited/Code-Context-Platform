#!/usr/bin/env bash
# Run on an authorized Docker build worker. The platform service never runs this script
# against repository-controlled build plugins; it compiles explicit source lists only.
set -euo pipefail
if [[ $# -lt 3 ]]; then
  echo "usage: run-isolated-kotlinc.sh KOTLINC_HOME OUTPUT_JAR RELATIVE_KT_OR_JAVA_FILE..." >&2
  exit 2
fi
kotlin_home="$(cd "$1" && pwd -P)"
output="$2"
shift 2
source_dir="$(pwd -P)"
image='eclipse-temurin:21-jdk-noble@sha256:dc333cdac241f073941f043792f2a2f9b790bfe7cd98ef2843c08880986708de'
work="$(mktemp -d)"
cid_file="$work/container-id"
runner=""
watchdog=""
cleanup() {
  if [[ -n "$watchdog" ]]; then kill "$watchdog" 2>/dev/null || true; fi
  if [[ -s "$cid_file" ]]; then
    read -r container < "$cid_file"
    [[ "$container" =~ ^[a-f0-9]{64}$ ]] && docker kill "$container" >/dev/null 2>&1 || true
  fi
  if [[ -n "$runner" ]]; then wait "$runner" 2>/dev/null || true; fi
  rm -rf -- "$work"
}
trap cleanup EXIT
for source in "$@"; do
  [[ "$source" != /* && "/$source/" != *"/../"* && -f "$source" ]] || exit 2
  [[ "$source" == *.kt || "$source" == *.java ]] || exit 2
done
classpath="${CCP_KOTLIN_DEPENDENCY_CLASSPATH:-}"
docker run --rm --cidfile "$cid_file" --pull=never --read-only --network none \
  --cap-drop=ALL --security-opt=no-new-privileges --user "$(id -u):$(id -g)" \
  --cpus 2 --memory 768m --pids-limit 96 \
  --tmpfs /tmp:rw,noexec,nosuid,nodev,mode=1777,size=192m \
  --mount "type=bind,source=$source_dir,target=/source,readonly" \
  --mount "type=bind,source=$kotlin_home,target=/kotlinc,readonly" \
  --mount "type=bind,source=$work,target=/artifact" --workdir /source \
  -e JAVA_HOME=/opt/java/openjdk \
  "$image" /bin/bash -c 'ulimit -f 32768; unset KOTLIN_COMPILER JAVA_TOOL_OPTIONS JDK_JAVA_OPTIONS BASH_ENV KOTLIN_OPTS;
    exec /kotlinc/bin/kotlinc -jvm-target 21 -Xno-optimized -d /artifact/out.jar '"${classpath:+-cp \"$classpath\"}"' "$@"' -- "$@" &
runner="$!"
(
  sleep 120 &
  sleeper="$!"
  trap 'kill "$sleeper" 2>/dev/null || true; exit 0' TERM INT
  wait "$sleeper"
  if [[ -s "$cid_file" ]]; then
    read -r container < "$cid_file"
    [[ "$container" =~ ^[a-f0-9]{64}$ ]] && docker kill "$container" >/dev/null 2>&1 || true
  fi
) &
watchdog="$!"
wait "$runner"
cp -- "$work/out.jar" "$output"
test -s "$output"
