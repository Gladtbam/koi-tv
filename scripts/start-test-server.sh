#!/usr/bin/env bash
# 在容器里开一个全新的 Jellyfin 或 Emby，设置好账号和影片，给 RealJellyfinTest、RealEmbyTest 用。
# CI 在模拟器测试之前运行它，需要 Docker。
#
# 用法：start-test-server.sh jellyfin|emby
#
# 只在本机的 8096 端口上能连，模拟器里的地址是 http://10.0.2.2:8096。
set -euo pipefail

KIND="${1:-}"
# 换版本时两处一起改：标签是给人看的，实际用的是后面的哈希
case "$KIND" in
    jellyfin)
        IMAGE="ghcr.io/jellyfin/jellyfin:12.4@sha256:fea863d0cd9ec445985d9c75fc6ed64e38a1d2766cf0c250a33d553f4fc1b771"
        ;;
    emby)
        IMAGE="docker.io/emby/embyserver:4.10.3.0@sha256:b5c1a00316672f54d91fbc96b8e5376d6a06590ddf728fcb7dd59976bbf8bab5"
        ;;
    *)
        echo "用法：$0 jellyfin|emby" >&2
        exit 2
        ;;
esac
NAME="koi-$KIND"
SETUP="$(dirname "$0")/setup-test-server.py"
MEDIA="${RUNNER_TEMP:-${TMPDIR:-/tmp}}/$NAME-media"

python3 "$SETUP" media "$MEDIA"
# 服务器在容器里用的是别的用户，要能删掉影片
chmod -R a+rwX "$MEDIA"
docker run --detach --name "$NAME" --publish 127.0.0.1:8096:8096 --volume "$MEDIA:/media" "$IMAGE" > /dev/null
if ! python3 "$SETUP" "$KIND" http://127.0.0.1:8096 /media; then
    docker logs --tail 50 "$NAME" >&2
    exit 1
fi
