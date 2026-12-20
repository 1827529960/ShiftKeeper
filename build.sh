#!/usr/bin/env bash
# ShiftKeeper 客户端构建脚本
#
# 用法：先配好这两个环境变量（也可以直接改下面的默认值）：
#   JAVA_HOME     JDK 17
#   ANDROID_HOME  Android SDK（含 platform-tools / build-tools）
#
# 小提示：Android Gradle Plugin 在 Windows 上对中文工程路径很不友好，
# 如果仓库路径带中文，建议复制到纯英文路径下再构建。
set -e

: "${JAVA_HOME:?请先设置 JAVA_HOME（需要 JDK 17）}"
: "${ANDROID_HOME:?请先设置 ANDROID_HOME（Android SDK 路径）}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"

cd "$(dirname "$0")"
exec ./gradlew "$@"
