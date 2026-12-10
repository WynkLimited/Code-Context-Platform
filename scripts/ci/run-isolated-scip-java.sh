#!/usr/bin/env bash
# Run on an authorized Docker build worker. The platform service never runs this script.
set -euo pipefail
if [[ $# -lt 3 ]]; then
  echo "usage: run-isolated-scip-java.sh PINNED_TOOL_DIRECTORY OUTPUT_SCIP RELATIVE_JAVA_FILE..." >&2
  exit 2
fi
tool_dir="$(cd "$1" && pwd -P)"
output="$2"
shift 2
source_dir="$(pwd -P)"
generator="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)/generate-scip-java.sh"
image='eclipse-temurin:21-jdk-noble@sha256:dc333cdac241f073941f043792f2a2f9b790bfe7cd98ef2843c08880986708de'
work="$(mktemp -d)"
cid_file="$work/container-id"
runner=""
watchdog=""
cleanup() {
  if [[ -n "$watchdog" ]]; then kill "$watchdog" 2>/dev/null || true; fi
  if [[ -s "$cid_file" ]]; then
    container="$(cat "$cid_file")"
    [[ "$container" =~ ^[a-f0-9]{64}$ ]] && docker kill "$container" >/dev/null 2>&1 || true
  fi
  if [[ -n "$runner" ]]; then wait "$runner" 2>/dev/null || true; fi
  rm -rf -- "$work"
}
trap cleanup EXIT
deps=()
if [[ -n "${SCIP_DEPENDENCIES:-}" ]]; then
  dep_dir="$(cd "$SCIP_DEPENDENCIES" && pwd -P)"
  deps=(--mount "type=bind,source=$dep_dir,target=/dependencies,readonly"
        --env 'CCP_SCIP_DEPENDENCY_CLASSPATH=/dependencies/*')
fi
docker run --rm --cidfile "$cid_file" --pull=never --read-only --network none \
  --cap-drop=ALL --security-opt=no-new-privileges --user "$(id -u):$(id -g)" \
  --cpus 2 --memory 768m --pids-limit 96 \
  --tmpfs /tmp:rw,noexec,nosuid,nodev,mode=1777,size=192m \
  --mount "type=bind,source=$source_dir,target=/source,readonly" \
  --mount "type=bind,source=$tool_dir,target=/scip-tools,readonly" \
  --mount "type=bind,source=$generator,target=/generate-scip-java.sh,readonly" \
  --mount "type=bind,source=$work,target=/artifact" --workdir /source ${deps[@]+"${deps[@]}"} \
  "$image" /bin/bash -c 'ulimit -f 32768; exec /bin/bash /generate-scip-java.sh /scip-tools /artifact/index.scip "$@"' -- "$@" &
runner="$!"
(
  sleep 120 &
  sleeper="$!"
  trap 'kill "$sleeper" 2>/dev/null || true; exit 0' TERM INT
  wait "$sleeper"
  if [[ -s "$cid_file" ]]; then
    container="$(cat "$cid_file")"
    [[ "$container" =~ ^[a-f0-9]{64}$ ]] && docker kill "$container" >/dev/null 2>&1 || true
  fi
) &
watchdog="$!"
set +e
wait "$runner"
status=$?
set -e
if [[ "$status" != 0 || ! -s "$work/index.scip" ]]; then
  echo "isolated scip-java produced no artifact (exit=$status)" >&2
  exit 1
fi
cp "$work/index.scip" "$output"
exit 0
