#!/system/bin/sh
set -e
export JAVA_HOME="/data/user/0/com.agy/files/usr/lib/jvm/java-17-openjdk"
export PATH="$JAVA_HOME/bin:/data/user/0/com.agy/files/usr/bin:$PATH"
export HOME="/data/user/0/com.agy/files"

PROJ="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
BUILD="$PROJ/build"
AJAR="${ANDROID_JAR:-$PROJ/tools/android.jar}"
LIBS="$PROJ/libs/shizuku-api.jar:$PROJ/libs/shizuku-provider.jar:$PROJ/libs/shizuku-shared.jar:$PROJ/libs/shizuku-aidl.jar:$PROJ/libs/annotation.jar"
KS="${KEYSTORE_PATH:-$PROJ/oneedge-debug.jks}"
KS_ALIAS="${KEY_ALIAS:-oneedge}"
KS_PASS="${KEYSTORE_PASS:-oneedge123}"
KEY_PASS="${KEY_PASS:-$KS_PASS}"
OUT_APK="$PROJ/AuroraFloat.apk"

rm -rf "$BUILD"
mkdir -p "$BUILD/res_flat" "$BUILD/gen" "$BUILD/obj" "$BUILD/dex"

echo "[1/5] Compiling resources with aapt2..."
aapt2 compile --dir "$PROJ/res" -o "$BUILD/res_flat/resources.zip"

echo "[2/5] Linking base APK..."
aapt2 link \
  -I "$AJAR" \
  --manifest "$PROJ/AndroidManifest.xml" \
  --java "$BUILD/gen" \
  --min-sdk-version 30 \
  --target-sdk-version 34 \
  -o "$BUILD/unaligned.apk" \
  "$BUILD/res_flat/resources.zip"

echo "[3/5] Compiling Java sources..."
SRCS=$(find "$PROJ/src" "$BUILD/gen" -name "*.java")
javac -source 11 -target 11 -g:none -encoding UTF-8 -Xlint:-options \
  -cp "$AJAR:$LIBS" \
  -d "$BUILD/obj" \
  $SRCS

echo "[4/5] Dexing (release) with d8..."
CLASSES=$(find "$BUILD/obj" -name "*.class")
d8 --release --min-api 30 --lib "$AJAR" --output "$BUILD/dex" \
  $CLASSES \
  "$PROJ/libs/shizuku-api.jar" \
  "$PROJ/libs/shizuku-provider.jar" \
  "$PROJ/libs/shizuku-shared.jar" \
  "$PROJ/libs/shizuku-aidl.jar"

echo "[5/5] Packaging, aligning and signing APK..."
python3 - <<EOF
import zipfile
with zipfile.ZipFile("$BUILD/unaligned.apk", "r") as zin, \
     zipfile.ZipFile("$BUILD/aligned.apk", "w") as zout:
    for item in zin.infolist():
        data = zin.read(item.filename)
        if item.filename == "resources.arsc":
            zi = zipfile.ZipInfo(item.filename)
            zi.compress_type = zipfile.ZIP_STORED
            # 4-byte align payload offset for Android 11+ (R+)
            header_len = 30 + len(zi.filename.encode("utf-8"))
            cur = zout.fp.tell() + header_len
            pad = (4 - (cur % 4)) % 4
            zi.extra = b"\x00" * pad
            zout.writestr(zi, data)
        else:
            zout.writestr(item, data)
    import glob, os
    for dex in sorted(glob.glob("$BUILD/dex/classes*.dex")):
        name = os.path.basename(dex)
        with open(dex, "rb") as df:
            ddata = df.read()
        zi = zipfile.ZipInfo(name)
        zi.compress_type = zipfile.ZIP_STORED
        header_len = 30 + len(name.encode("utf-8"))
        cur = zout.fp.tell() + header_len
        pad = (4 - (cur % 4)) % 4
        zi.extra = b"\x00" * pad
        zout.writestr(zi, ddata)
EOF

if [ ! -f "$KS" ]; then
  keytool -genkeypair -v -keystore "$KS" -storetype PKCS12 \
    -alias "$KS_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$KS_PASS" -keypass "$KEY_PASS" \
    -dname "CN=AuroraFloat, OU=Local, O=Local, C=US" >/dev/null 2>&1
fi

apksigner sign --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true \
  --ks "$KS" --ks-key-alias "$KS_ALIAS" \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KEY_PASS" \
  --out "$OUT_APK" "$BUILD/aligned.apk"

apksigner verify --verbose "$OUT_APK" | head -n 5
ls -lh "$OUT_APK"
if [ -d /storage/emulated/0/Documents ]; then
  cp "$OUT_APK" /storage/emulated/0/Documents/AuroraFloat.apk
  rm -f /storage/emulated/0/Documents/OneEdge.apk
  echo "[OK] Built & copied to /storage/emulated/0/Documents/AuroraFloat.apk"
else
  echo "[OK] Built $OUT_APK"
fi
rm -f "$PROJ/OneEdge.apk"
