#!/usr/bin/env bash
# 检查已连接的 Android 手机；有设备就把最新 debug APK 装上去（保留数据）。
# 用法：scripts/install_phone.sh [--build]  （--build 先重新构建再装）
set -euo pipefail

cd "$(dirname "$0")/.."

APK="app/build/outputs/apk/debug/app-debug.apk"

if ! command -v adb >/dev/null 2>&1; then
  echo "找不到 adb，跳过手机安装。"
  exit 0
fi

# 只认已授权在线的设备，unauthorized / offline 不算
DEVICE="$(adb devices | awk 'NR > 1 && $2 == "device" { print $1; exit }')"

if [ -z "$DEVICE" ]; then
  echo "没有检测到已连接并授权的手机，跳过安装。"
  exit 0
fi

if [ "${1:-}" = "--build" ] || [ ! -f "$APK" ]; then
  echo "构建 debug 包..."
  case "$(uname -s)" in
    MINGW* | MSYS* | CYGWIN*) ./gradlew.bat :app:assembleDebug --console=plain -q ;;
    *) ./gradlew :app:assembleDebug --console=plain -q ;;
  esac
fi

echo "安装到 $DEVICE ..."
adb -s "$DEVICE" install -r "$APK"
