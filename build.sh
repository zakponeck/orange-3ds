#!/usr/bin/env bash
# Orange 3DS — nucleo Azahar (continuacion abierta de Citra), libretro oficial
# Android arm64, GPL-3.0+. Fuente: https://github.com/azahar-emu/azahar
# El nucleo se descarga del Release oficial fijado abajo; la app y el puente
# libretro son codigo propio de zakponeck publicado en este repositorio.
# Requiere JDK 17, Android SDK 35/build-tools 35 y NDK r26. Solo arm64-v8a
# (Azahar Android es 64-bit) y Android 10+ con OpenGL ES 3.2.
set -euo pipefail
cd "$(dirname "$0")"; ROOT="$PWD"; WORK="${WORK:-$ROOT/.build}"; mkdir -p "$WORK"
export JAVA_HOME="${JAVA_HOME:-$HOME/jdk17}"; export PATH="$JAVA_HOME/bin:$PATH"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-$HOME/workspace/android-ndk-r26d}"
AZAHAR_VERSION="${AZAHAR_VERSION:-2127.1.1}"
CORE_ZIP="azahar-libretro-android-arm64-v8a-$AZAHAR_VERSION.zip"
CORE_URL="https://github.com/azahar-emu/azahar/releases/download/$AZAHAR_VERSION/$CORE_ZIP"

if [ ! -f "$WORK/$CORE_ZIP" ]; then
  echo "Descargando nucleo Azahar $AZAHAR_VERSION oficial..."
  curl -fL "$CORE_URL" -o "$WORK/$CORE_ZIP"
fi
rm -rf "$WORK/core"; mkdir -p "$WORK/core"
unzip -o -q "$WORK/$CORE_ZIP" -d "$WORK/core"
test -f "$WORK/core/azahar_libretro.so"
# Licencia GPL-3.0 del nucleo, desde la fuente oficial fijada
# Licencia: se refresca si hay red; si no, se conserva la ya incluida.
if curl -fsL "https://raw.githubusercontent.com/azahar-emu/azahar/$AZAHAR_VERSION/LICENSE" \
     -o app/src/main/assets/LICENSE-Azahar.txt.tmp; then
  mv app/src/main/assets/LICENSE-Azahar.txt.tmp app/src/main/assets/LICENSE-Azahar.txt
else
  rm -f app/src/main/assets/LICENSE-Azahar.txt.tmp
  test -s app/src/main/assets/LICENSE-Azahar.txt
fi
rm -f app/src/main/assets/LICENSE-Mupen64Plus.txt

rm -rf "$WORK/apk"; mkdir -p "$WORK/apk/lib/arm64-v8a"
cp "$WORK/core/azahar_libretro.so" "$WORK/apk/lib/arm64-v8a/libazahar.so"
echo "=== Puente Orange arm64-v8a ==="
"$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/clang" \
  --target=aarch64-linux-android29 -O3 -DNDEBUG -fPIC -shared -Wl,-z,max-page-size=16384 \
  -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" \
  app/src/main/cpp/orange_bridge.c -o "$WORK/apk/lib/arm64-v8a/liborange.so" \
  -ldl -llog -landroid -lEGL -lGLESv3
"$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" \
  --strip-unneeded "$WORK/apk/lib/arm64-v8a/liborange.so" || true

BT="$ANDROID_HOME/build-tools/35.0.0"; PLATFORM="$ANDROID_HOME/platforms/android-35/android.jar"
rm -rf "$WORK/classes" "$WORK/gen"; mkdir -p "$WORK/classes"
"$BT/aapt2" compile --dir app/src/main/res -o "$WORK/res.zip"
"$BT/aapt2" link -o "$WORK/unsigned.apk" -I "$PLATFORM" \
  --manifest app/src/main/AndroidManifest.xml -A app/src/main/assets "$WORK/res.zip" \
  --java "$WORK/gen" --min-sdk-version 29 --target-sdk-version 35
find app/src/main/java "$WORK/gen" -name '*.java' > "$WORK/sources.txt"
javac -encoding UTF-8 -source 17 -target 17 -cp "$PLATFORM" -d "$WORK/classes" @"$WORK/sources.txt"
"$BT/d8" --lib "$PLATFORM" --min-api 29 --output "$WORK" $(find "$WORK/classes" -name '*.class')

cp "$WORK/unsigned.apk" "$WORK/orange.apk"
(cd "$WORK" && zip -q orange.apk classes.dex && zip -q -r orange.apk apk/lib)
python3 - "$WORK" <<'PY'
import zipfile, shutil, sys, os
os.chdir(sys.argv[1])
src=zipfile.ZipFile('orange.apk'); out=zipfile.ZipFile('orange2.apk','w',zipfile.ZIP_DEFLATED)
for item in src.infolist():
    name=item.filename[4:] if item.filename.startswith('apk/') else item.filename
    comp=zipfile.ZIP_STORED if name.endswith('.so') or name=='resources.arsc' else zipfile.ZIP_DEFLATED
    lvl=9 if name.endswith('.so') else 6
    out.writestr(zipfile.ZipInfo(name),src.read(item.filename),compress_type=comp,compresslevel=lvl)
out.close(); src.close(); shutil.move('orange2.apk','orange.apk')
PY
"$BT/zipalign" -f -p 4 "$WORK/orange.apk" "$WORK/orange-aligned.apk"
KEYSTORE="${ORANGE_KEYSTORE:-$HOME/workspace/orange-3ds-signing/orange-3ds.p12}"
if [ -n "${ORANGE_KEYSTORE_PASSWORD:-}" ]; then PASS="$ORANGE_KEYSTORE_PASSWORD";
else PASS="$(cat "$HOME/workspace/orange-3ds-signing/password.txt")"; fi
VERSION="$(grep -o 'android:versionName="[^"]*"' app/src/main/AndroidManifest.xml | cut -d'"' -f2)"
OUT="$ROOT/Orange-3DS-v$VERSION.apk"
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-type PKCS12 --ks-pass "pass:$PASS" \
  --key-pass "pass:$PASS" --min-sdk-version 24 --v1-signing-enabled true --v2-signing-enabled true \
  --v3-signing-enabled true --v4-signing-enabled false \
  --out "$OUT" "$WORK/orange-aligned.apk"
"$BT/apksigner" verify --print-certs "$OUT" | grep -E "DN:|SHA-256"
"$BT/zipalign" -c -p 4 "$OUT"
python3 - "$OUT" <<'PY'
import sys,zipfile
z=zipfile.ZipFile(sys.argv[1]); names=z.namelist()
for lib in ("libazahar.so","liborange.so"):
    assert f"lib/arm64-v8a/{lib}" in names, f"Falta lib/arm64-v8a/{lib}"
bad=[i.filename for i in z.infolist() if (i.filename=="resources.arsc" or i.filename.endswith(".so"))
     and i.compress_type!=zipfile.ZIP_STORED]
assert not bad,bad
print("APK arm64 OK")
PY
cp "$OUT" "$ROOT/orange.apk"
ls -lh "$OUT"; echo "APK listo: $OUT"
