#!/usr/bin/env bash
# Compila el APK de MUA para Android (arm64-v8a). Se ejecuta dentro de WSL.
#   build_apk.sh            compila
#   build_apk.sh clean      borra la compilación nativa y compila de cero
set -euo pipefail
. /etc/profile.d/mua-android.sh

SRC=/root/mua/proyecto                       # copia en WSL de E:\Port Aliance\proyecto
REXSDK=${REXSDK_DIR:-/root/mua/rexglue-mua}
BT=$ANDROID_HOME/build-tools/36.0.0
JAR=$ANDROID_HOME/platforms/android-36/android.jar
NDK=$ANDROID_NDK_HOME
BUILD=/root/mua/build-apk
NATIVE=/root/mua/build-android
STAGE=$BUILD/stage
OUT="/mnt/e/Port Aliance/apk"

rsync -a --delete "/mnt/e/Port Aliance/proyecto/" "$SRC/"
[ "${1:-}" = clean ] && rm -rf "$NATIVE"
VERSION=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' "$SRC/android/AndroidManifest.xml")
APK=$BUILD/mua-android-$VERSION.apk
rm -rf "$BUILD"; mkdir -p "$STAGE/lib/arm64-v8a" "$OUT"

echo "== nativo =="
if [ ! -f "$NATIVE/build.ninja" ]; then
  cmake -S "$SRC/android/cpp" -B "$NATIVE" -G Ninja \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-29 -DANDROID_STL=c++_shared \
    -DCMAKE_BUILD_TYPE=Release -DREXSDK_DIR="$REXSDK" > "$BUILD/configure.log"
fi
cmake --build "$NATIVE" --target rexruntime rexgpu-xenos main main_hook hook_impl file_redirect_hook gsl_alloc_hook -- -j22 \
  > "$BUILD/native.log" 2>&1 || { grep -E "error|FAILED" "$BUILD/native.log" | head -30; exit 1; }

for name in libmain.so librexruntime.so librexgpu-xenos.so libSDL3.so librex_android_gpu_driver.so \
            libmain_hook.so libhook_impl.so libfile_redirect_hook.so libgsl_alloc_hook.so; do
  f=$(find "$REXSDK/out/android-arm64" "$NATIVE" -maxdepth 1 -type f -name "$name" | head -1)
  [ -n "$f" ] || { echo "falta $name" >&2; exit 1; }
  cp "$f" "$STAGE/lib/arm64-v8a/$name"
done
cp "$NDK/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/aarch64-linux-android/libc++_shared.so" "$STAGE/lib/arm64-v8a/"
"$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" --strip-unneeded "$STAGE"/lib/arm64-v8a/*.so

echo "== java + empaquetado =="
mkdir -p "$BUILD/classes" "$BUILD/dex" "$BUILD/gen" "$BUILD/assets"
# Configuración de MUA (ajustes de compatibilidad del runtime); la app la copia a files/home.
cp /root/mua/mua-recomp/config/marvel_ultimate_alliance.toml "$BUILD/assets/"
# Recursos (ícono): android/res; se regeneran con android/logo/generar_logo.py.
"$BT/aapt2" compile --dir "$SRC/android/res" -o "$BUILD/res.zip"
"$BT/aapt2" link -o "$BUILD/base.apk" --manifest "$SRC/android/AndroidManifest.xml" -A "$BUILD/assets" \
  -R "$BUILD/res.zip" --auto-add-overlay \
  -I "$JAR" --min-sdk-version 29 --target-sdk-version 36 --java "$BUILD/gen"
SDL_JAVA=$REXSDK/thirdparty/sdl3/android-project/app/src/main/java
javac --release 17 -nowarn -classpath "$JAR" -d "$BUILD/classes" \
  $(find "$SDL_JAVA" "$SRC/android/java" "$BUILD/gen" -name '*.java')
"$BT/d8" --release --min-api 29 --lib "$JAR" --output "$BUILD/dex" $(find "$BUILD/classes" -name '*.class')
cp "$BUILD/dex/classes.dex" "$STAGE/classes.dex"
cp "$BUILD/base.apk" "$BUILD/unaligned.apk"
(cd "$STAGE" && zip -q -X "$BUILD/unaligned.apk" classes.dex && zip -q -X -0 -r "$BUILD/unaligned.apk" lib)
"$BT/zipalign" -f -P 16 4 "$BUILD/unaligned.apk" "$BUILD/aligned.apk"

KEY=/root/mua/debug.keystore
[ -f "$KEY" ] || keytool -genkeypair -keystore "$KEY" -storepass android -keypass android \
  -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
"$BT/apksigner" sign --ks "$KEY" --ks-pass pass:android --key-pass pass:android --out "$APK" "$BUILD/aligned.apk"
cp "$APK" "$OUT/"
ls -lh "$OUT/$(basename "$APK")"
