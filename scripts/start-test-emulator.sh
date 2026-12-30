#!/usr/bin/env bash
# 建一个新的电视模拟器并在后台启动，等它开完机。CI 用它跑设备测试（connectedDebugAndroidTest）。
#
# 用法：start-test-emulator.sh <系统镜像>，比如 "system-images;android-31;android-tv;x86"
# 需要 ANDROID_HOME，镜像没装时会下载。模拟器的日志写到 $RUNNER_TEMP/emulator.log。
set -euo pipefail

IMAGE="$1"
NAME=koi-test
LOG="${RUNNER_TEMP:-${TMPDIR:-/tmp}}/emulator.log"
BOOT_TIMEOUT=300
# 写明模拟器放在哪里：不写的话，新版 avdmanager 会放进 XDG_CONFIG_HOME（GitHub 的运行器设了它），别的工具找不到
export ANDROID_AVD_HOME="${ANDROID_AVD_HOME:-$HOME/.android/avd}"
mkdir -p "$ANDROID_AVD_HOME"
TOOLS="$ANDROID_HOME/cmdline-tools/latest/bin"
ADB="$ANDROID_HOME/platform-tools/adb"

# yes 会因为对方先退出而失败，许可有没有接受由下一条命令检查
yes | "$TOOLS/sdkmanager" --licenses > /dev/null || true
"$TOOLS/sdkmanager" emulator platform-tools "$IMAGE" > /dev/null
echo no | "$TOOLS/avdmanager" create avd --force --name "$NAME" --package "$IMAGE" --device tv_1080p
# 默认的数据分区有 10 GB，CI 的磁盘不一定够；测试只装几个小安装包
config="$ANDROID_AVD_HOME/$NAME.avd/config.ini"
grep -v '^disk.dataPartition.size=' "$config" > "$config.new"
echo "disk.dataPartition.size=2G" >> "$config.new"
mv "$config.new" "$config"

# 先启动 adb，让它把调试密钥生成好：新建的模拟器只认建数据分区时的那份密钥。
# 两边同时启动的话会各生成一份，对不上时 adb 一直是 unauthorized，重启也没用
"$ADB" start-server

nohup "$ANDROID_HOME/emulator/emulator" -avd "$NAME" \
    -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -camera-back none \
    > "$LOG" 2>&1 &
pid=$!

deadline=$((SECONDS + BOOT_TIMEOUT))
until [ "$("$ADB" shell getprop sys.boot_completed 2> /dev/null | tr -d '\r')" = 1 ]; do
    if ! kill -0 "$pid" 2> /dev/null || [ "$SECONDS" -ge "$deadline" ]; then
        echo "模拟器没有启动成功，adb 看到的设备和日志最后几行：" >&2
        "$ADB" devices >&2 || true
        tail -20 "$LOG" >&2
        exit 1
    fi
    sleep 2
done
echo "模拟器已启动，用了 $SECONDS 秒"
