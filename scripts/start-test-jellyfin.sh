#!/usr/bin/env bash
# 在容器里开一个全新的 Jellyfin，设置好账号和影片，给 RealJellyfinTest 用。CI 在模拟器测试之前运行它，需要 Docker。
#
# 只在本机的 8096 端口上能连，模拟器里的地址是 http://10.0.2.2:8096。
set -euo pipefail

# 换版本时两处一起改：标签是给人看的，实际用的是后面的哈希
IMAGE="ghcr.io/jellyfin/jellyfin:12.4@sha256:fea863d0cd9ec445985d9c75fc6ed64e38a1d2766cf0c250a33d553f4fc1b771"
NAME=koi-jellyfin
SETUP="$(dirname "$0")/setup-test-jellyfin.py"
MEDIA="${RUNNER_TEMP:-${TMPDIR:-/tmp}}/koi-jellyfin-media"

python3 "$SETUP" media "$MEDIA"
docker run --detach --name "$NAME" --publish 127.0.0.1:8096:8096 --volume "$MEDIA:/media" "$IMAGE" > /dev/null
if ! python3 "$SETUP" server http://127.0.0.1:8096 /media; then
    docker logs --tail 50 "$NAME" >&2
    exit 1
fi
