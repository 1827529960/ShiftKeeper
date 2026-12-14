#!/usr/bin/env bash
# ShiftKeeper 构建脚本（纯 ASCII 路径版）
#
# 说明：Android Gradle Plugin 在 Windows 上不支持含中文的工程路径，
# 因此实际构建在 D:/tools/build/ShiftKeeper 进行，
# D:/软件/ShiftKeeper 为源码副本（同一份代码，改完重新跑本脚本即可自动同步）。
# 友盟推送的 Message Secret 不写在代码里，构建时从环境变量读取。
# 发布前请先设置：export UMENG_PUSH_MESSAGE_SECRET=<你的 Message Secret>
# 未设置时推送相关功能不可用（Secret 为空），但不影响其余功能。
export JAVA_HOME="D:/tools/jdk17/jdk-17.0.2"
export ANDROID_HOME="D:/tools/sdk"
export ANDROID_SDK_ROOT="D:/tools/sdk"
export GRADLE_USER_HOME="D:/tools/gradle-home"
export PATH="$JAVA_HOME/bin:$D:/tools/sdk/platform-tools:$PATH"

PY="/c/Users/国能宣华光伏电站007/.workbuddy/binaries/python/versions/3.13.12/python"
SRC="D:/软件/ShiftKeeper"
BUILD="D:/tools/build/ShiftKeeper"

# 同步源码（排除构建产物与本机配置）
"$PY" "D:/工具/sync_src.py" "$SRC" "$BUILD" || exit 1

cd "$BUILD" || exit 1
exec "D:/tools/gradle-8.11.1/bin/gradle" "$@"
