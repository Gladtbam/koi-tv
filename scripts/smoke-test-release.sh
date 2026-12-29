#!/usr/bin/env bash
# 把正式版安装包装到已经开着的模拟器上打开，确认第一页显示出来、没有崩溃。
# 别的测试跑的都是没有压缩的版本：R8 压缩时多删了东西，编译和那些测试都发现不了，打开正式版才会崩溃。
#
# 加上 --error-reports 时，在说明页上打开错误报告再继续：收集错误报告的库只在这时启动，压缩时也可能多删了
# 它的东西。安装包要带着这个功能（构建时给了 DSN）。
#
# 用法：smoke-test-release.sh <未签名的 APK> [--error-reports]
# 需要 ANDROID_HOME 和 JDK。用临时生成的密钥签名，测完卸载；设备上已经装着 Koi 正式版时不测，免得删掉它的数据。
set -euo pipefail

APK="$1"
ERROR_REPORTS="${2:-}"
PACKAGE=io.github.gladtbam.koi
SHOW_TIMEOUT=90
# 显示出来以后再看这么久：启动后过一会儿才做的事（连服务器、检查更新）也可能崩溃
WATCH_SECONDS=15
ADB="$ANDROID_HOME/platform-tools/adb"
APKSIGNER=$(printf '%s\n' "$ANDROID_HOME"/build-tools/*/apksigner | sort -V | tail -1)

if "$ADB" shell pm list packages "$PACKAGE" | tr -d '\r' | grep -x "package:$PACKAGE" > /dev/null; then
    echo "设备上已经装着 $PACKAGE，先卸载再测" >&2
    exit 1
fi

work=$(mktemp -d)
installed=
cleanup() {
    [ -z "$installed" ] || "$ADB" uninstall "$PACKAGE" > /dev/null || true
    rm -rf "$work"
}
trap cleanup EXIT

keytool -genkeypair -keystore "$work/key.jks" -storepass koi-smoke -alias smoke -keyalg RSA \
    -validity 2 -dname CN=smoke 2> /dev/null
"$APKSIGNER" sign --ks "$work/key.jks" --ks-pass pass:koi-smoke --out "$work/koi.apk" "$APK"

"$ADB" install "$work/koi.apk" > /dev/null
installed=1
"$ADB" logcat -c
"$ADB" shell am start -W -n "$PACKAGE/.MainActivity" > /dev/null

fail() {
    echo "$1" >&2
    "$ADB" logcat -d -v brief '*:E' | tail -60 >&2
    exit 1
}

# 下面都不用 grep -q：它找到就退出，前面的命令还在写时会被当成失败（pipefail）

# 崩溃后进程没了，或者系统又把它启动起来，两种都要认出来
check_alive() {
    if "$ADB" logcat -d -v brief AndroidRuntime:E '*:S' | grep "Process: $PACKAGE" > /dev/null; then
        fail "正式版崩溃了"
    fi
    [ -n "$("$ADB" shell pidof "$PACKAGE" | tr -d '\r')" ] || fail "正式版的进程没了"
}

# 界面上属于 Koi 的控件，一行一个
nodes() {
    "$ADB" shell uiautomator dump /sdcard/koi-smoke.xml > /dev/null 2>&1 || return 1
    "$ADB" shell cat /sdcard/koi-smoke.xml | tr '>' '\n' | grep "package=\"$PACKAGE\""
}

# 等界面上有符合 $1 的控件，$2 是等不到时的说明
wait_for() {
    local deadline=$((SECONDS + SHOW_TIMEOUT))
    until nodes | grep "$1" > /dev/null; do
        check_alive
        [ "$SECONDS" -lt "$deadline" ] || fail "$2"
        sleep 1
    done
}

# 有文字才算显示出来了：只看进程的话，停在空白页也算
wait_for 'text="[^"]' "正式版打开 $SHOW_TIMEOUT 秒后还没有显示内容"
if [ "$ERROR_REPORTS" = --error-reports ]; then
    wait_for 'checkable="true"' "说明页上没有错误报告的开关"
    # 焦点在“继续”上，开关在它上面；从开关往下可能落在旁边的“使用条款”上，“继续”在最左边
    "$ADB" shell input keyevent DPAD_UP DPAD_CENTER
    wait_for 'checked="true"' "说明页上的错误报告没打开"
    "$ADB" shell input keyevent DPAD_DOWN DPAD_LEFT DPAD_LEFT DPAD_CENTER
    wait_for 'class="android.widget.EditText"' "看完说明页没有到登录页"
fi
"$ADB" shell rm -f /sdcard/koi-smoke.xml

for _ in $(seq "$WATCH_SECONDS"); do
    check_alive
    sleep 1
done
echo "正式版能打开，第一页显示正常"
