#!/usr/bin/env bash
# Run the pinned Linux indexer on a disposable Docker worker.
set -euo pipefail
IMAGE="${ZOEKT_DOCKER_IMAGE:-ghcr.io/sourcegraph/zoekt:0.0.0-20261209204717-f1cdc96a6912@sha256:0ef05ce45089f2849d5fa76e47bd5efb886617dcb0e31717b8825c129ba0a4ec}"
if [[ $# != 8 || "$1" != -index || "$3" != -branches || "$5" != -incremental || "$6" != -meta || ! "$4" =~ ^[0-9a-fA-F]{40}$ ]]; then
  echo "usage: zoekt-git-index-docker.sh -index INDEX -branches COMMIT -incremental -meta METADATA CHECKOUT" >&2
  exit 2
fi
index="$(cd "$2" && pwd -P)"
metadata="$(cd "$(dirname "$7")" && pwd -P)/$(basename "$7")"
checkout="$(cd "$8" && pwd -P)"
if [[ "$metadata" != "$index/"* || ! -f "$metadata" || -L "$metadata" ]]; then
  echo "expected metadata for the selected shard directory" >&2
  exit 2
fi
exec docker run --rm --pull=never --network none --read-only \
  --cap-drop=ALL --security-opt=no-new-privileges --user "$(id -u):$(id -g)" \
  --cpus 2 --memory 1g --pids-limit 128 --tmpfs /tmp:rw,nosuid,nodev,size=128m \
  --env GIT_CONFIG_COUNT=1 --env GIT_CONFIG_KEY_0=safe.directory --env "GIT_CONFIG_VALUE_0=$checkout" \
  --mount "type=bind,source=$index,target=$index" \
  --mount "type=bind,source=$checkout,target=$checkout,readonly" \
  --entrypoint /usr/local/bin/zoekt-git-index "$IMAGE" \
  -index "$index" -branches "$4" -incremental -meta "$metadata" "$checkout"
