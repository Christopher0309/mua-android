#!/usr/bin/env bash
# Prepara Ubuntu 24.04 (WSL) para el port de MUA a Android. Ejecutar como root, una vez.
# Instala: clang/lld 20, cmake, ninja, python, JDK 17, Android SDK (platform 36, build-tools 36) y NDK 29.
set -euo pipefail
export DEBIAN_FRONTEND=noninteractive

NDK_VERSION=29.0.14206865
CMDLINE_TOOLS_ZIP=commandlinetools-linux-13114758_latest.zip
ANDROID_HOME=/opt/android-sdk

echo "== Paquetes base"
apt-get update
apt-get install -y --no-install-recommends ca-certificates curl gnupg git unzip zip xz-utils rsync file patch \
  build-essential ninja-build cmake pkg-config python3 python3-pip python3-venv openjdk-17-jdk-headless \
  libvulkan-dev libx11-dev libx11-xcb-dev libxext-dev libxrender-dev libgl1-mesa-dev libxrandr-dev libxcursor-dev libxi-dev libxfixes-dev libxss-dev \
  libwayland-dev wayland-protocols libxkbcommon-dev libasound2-dev libpulse-dev libudev-dev libdbus-1-dev \
  libgtk-3-dev

echo "== LLVM 20"
if ! command -v clang-20 >/dev/null; then
  curl -fsSL https://apt.llvm.org/llvm-snapshot.gpg.key | gpg --dearmor --yes -o /usr/share/keyrings/llvm.gpg
  echo "deb [signed-by=/usr/share/keyrings/llvm.gpg] http://apt.llvm.org/noble/ llvm-toolchain-noble-20 main" \
    > /etc/apt/sources.list.d/llvm-20.list
  apt-get update
  apt-get install -y --no-install-recommends clang-20 lld-20 llvm-20 libclang-rt-20-dev
fi

echo "== Android SDK y NDK"
if [ ! -x "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" ]; then
  mkdir -p "$ANDROID_HOME/cmdline-tools"
  curl -fsSL -o /tmp/cmdline-tools.zip "https://dl.google.com/android/repository/$CMDLINE_TOOLS_ZIP"
  unzip -q -o /tmp/cmdline-tools.zip -d /tmp/cmdline-tools
  rm -rf "$ANDROID_HOME/cmdline-tools/latest"
  mv /tmp/cmdline-tools/cmdline-tools "$ANDROID_HOME/cmdline-tools/latest"
  rm -rf /tmp/cmdline-tools /tmp/cmdline-tools.zip
fi
SDKM="$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager"
yes | "$SDKM" --sdk_root="$ANDROID_HOME" --licenses >/dev/null || true
"$SDKM" --sdk_root="$ANDROID_HOME" "platform-tools" "platforms;android-36" "build-tools;36.0.0" "ndk;$NDK_VERSION"

cat > /etc/profile.d/mua-android.sh <<EOF
export ANDROID_HOME=$ANDROID_HOME
export ANDROID_NDK_HOME=$ANDROID_HOME/ndk/$NDK_VERSION
export PATH=\$PATH:$ANDROID_HOME/platform-tools
EOF

echo "== Versiones"
clang-20 --version | head -1
cmake --version | head -1
ninja --version
java -version 2>&1 | head -1
ls "$ANDROID_HOME/ndk"
echo "LISTO"
