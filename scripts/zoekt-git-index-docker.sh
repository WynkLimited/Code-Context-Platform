#!/usr/bin/env bash
# Darwin/host wrapper: run the CI-pinned Linux zoekt-git-index inside Docker against bind-mounted repos.
# Usage: ZOEKT_INDEXER=$PWD/scripts/zoekt-git-index-docker.sh ...
set -euo pipefail
IMAGE="${ZOEKT_DOCKER_IMAGE:-ghcr.io/sourcegraph/zoekt:0.0.0-20261209204717-f1cdc96a6912@sha256:0ef05ce45089f2849d5fa76e47bd5efb886617dcb0e31717b8825c129ba0a4ec}"
# Rewrite absolute host paths so the container sees the same trees under /work.
args=()
mounts=()
declare -A seen=()
for arg in "$@"; do
  if [[ "$arg" == /* && -e "$arg" ]]; then
    dir="$arg"
    [[ -f "$arg" ]] && dir="$(dirname "$arg")"
    # Mount the nearest existing directory once.
    while [[ ! -d "$dir" && "$dir" != "/" ]]; do dir="$(dirname "$dir")"; done
    if [[ -z "${seen[$dir]+x}" ]]; then
      mounts+=(-v "$dir:$dir")
      seen[$dir]=1
    fi
  fi
  args+=("$arg")
done
exec docker run --rm --network host "${mounts[@]}" --entrypoint zoekt-git-index "$IMAGE" "${args[@]}"
