#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
OUT_DIR="${OUT_DIR:-$ROOT/build}"
APK_NAME="${APK_NAME:-WAS-A-SENDER-Keygen-Preview-Cinza.apk}"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"

if [ -z "$SDK" ] || [ ! -d "$SDK" ]; then
  echo "ERROR: ANDROID_SDK_ROOT / ANDROID_HOME nao encontrado." >&2
  exit 1
fi

BUILD_TOOLS_VER="$(ls -1 "$SDK/build-tools" | sort -V | tail -n 1)"
BT="$SDK/build-tools/$BUILD_TOOLS_VER"
PLATFORM_DIR=""
for api in 35 34 36; do
  if [ -f "$SDK/platforms/android-$api/android.jar" ]; then
    PLATFORM_DIR="$SDK/platforms/android-$api"
    break
  fi
done
if [ -z "$PLATFORM_DIR" ]; then
  PLATFORM_DIR="$(ls -1d "$SDK/platforms"/android-* | sort -V | tail -n 1)"
fi
ANDROID_JAR="$PLATFORM_DIR/android.jar"
PREVIEW_ACTIVITY="$ROOT/src/com/wasasender/keygen/preview/PreviewPackageActivity.java"

for required in "$BT/aapt2" "$BT/d8" "$BT/zipalign" "$BT/apksigner" "$ANDROID_JAR" "$PREVIEW_ACTIVITY"; do
  if [ ! -e "$required" ]; then
    echo "ERROR: recurso de build ausente: $required" >&2
    exit 1
  fi
done
for required in "$ROOT/preview.html" "$ROOT/preview-tailwind.css" \
                "$ROOT/res/drawable-nodpi/was_logo.png" "$ROOT/preview-res/values/styles.xml"; do
  if [ ! -f "$required" ]; then
    echo "ERROR: fonte do preview cinza ausente: $required" >&2
    exit 1
  fi
done

echo "Preview source: $ROOT/preview.html"
echo "Using build-tools=$BUILD_TOOLS_VER platform=$(basename "$PLATFORM_DIR")"

# Clean output first; the APK is rebuilt only from the current gray preview and its local assets.
rm -rf "$OUT_DIR"
mkdir -p "$OUT_DIR/package-res/drawable-nodpi" "$OUT_DIR/package-res/values" \
         "$OUT_DIR/assets/res/drawable-nodpi" "$OUT_DIR/gen" "$OUT_DIR/obj" "$OUT_DIR/dex"
cp "$ROOT/preview.html" "$OUT_DIR/assets/preview.html"
cp "$ROOT/preview-tailwind.css" "$OUT_DIR/assets/preview-tailwind.css"
cp "$ROOT/res/drawable-nodpi/was_logo.png" \
  "$OUT_DIR/assets/res/drawable-nodpi/was_logo.png"
cp "$ROOT/res/drawable-nodpi/was_logo.png" \
  "$OUT_DIR/package-res/drawable-nodpi/was_logo.png"
cp "$ROOT/preview-res/values/styles.xml" "$OUT_DIR/package-res/values/styles.xml"
cmp -s "$ROOT/preview.html" "$OUT_DIR/assets/preview.html"
cmp -s "$ROOT/preview-tailwind.css" "$OUT_DIR/assets/preview-tailwind.css"

# 1. Compile only the minimal resources used by the preview WebView shell.
"$BT/aapt2" compile --dir "$OUT_DIR/package-res" -o "$OUT_DIR/res.zip"

# 2. Link the manifest and create R.java. No legacy native app resources are staged.
"$BT/aapt2" link \
  -o "$OUT_DIR/base.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$ROOT/AndroidManifest.xml" \
  --java "$OUT_DIR/gen" \
  --min-sdk-version 23 \
  --target-sdk-version 34 \
  --version-code 1 \
  --version-name "1.2.0" \
  --auto-add-overlay \
  "$OUT_DIR/res.zip"

# 3. Compile the preview WebView entry only; MainActivity and legacy Java screens are excluded.
printf '%s\n' "$PREVIEW_ACTIVITY" > "$OUT_DIR/sources.txt"
find "$OUT_DIR/gen" -name '*.java' -print >> "$OUT_DIR/sources.txt"
javac \
  -source 8 -target 8 -Xlint:-options \
  -encoding UTF-8 \
  -classpath "$ANDROID_JAR" \
  -d "$OUT_DIR/obj" \
  @"$OUT_DIR/sources.txt"

# 4. Convert the preview host to DEX.
find "$OUT_DIR/obj" -name '*.class' -print > "$OUT_DIR/classes.txt"
mapfile -t CLASSES < "$OUT_DIR/classes.txt"
"$BT/d8" \
  --release \
  --min-api 23 \
  --lib "$ANDROID_JAR" \
  --output "$OUT_DIR/dex" \
  "${CLASSES[@]}"

# 5. Package the compiled HTML, CSS and logo at the same relative paths as the preview.
cp "$OUT_DIR/base.apk" "$OUT_DIR/unaligned.apk"
(cd "$OUT_DIR/dex" && zip -q -j "$OUT_DIR/unaligned.apk" classes*.dex)
(cd "$OUT_DIR" && zip -q -r "$OUT_DIR/unaligned.apk" assets)

# 6. Align and sign the APK.
"$BT/zipalign" -p -f 4 "$OUT_DIR/unaligned.apk" "$OUT_DIR/aligned.apk"
KS="${KEYSTORE_PATH:-$OUT_DIR/ephemeral-release.p12}"
KS_PASS="${KEYSTORE_PASS:-was-preview-sign-$(head -c 16 /dev/urandom | od -An -tx1 | tr -d ' \n')}"
KS_ALIAS="${KEYSTORE_ALIAS:-waspreview}"
if [ ! -f "$KS" ]; then
  keytool -genkeypair -noprompt \
    -keystore "$KS" \
    -storetype PKCS12 \
    -storepass "$KS_PASS" \
    -keypass "$KS_PASS" \
    -alias "$KS_ALIAS" \
    -keyalg RSA \
    -keysize 2048 \
    -validity 10000 \
    -dname "CN=WAS Keygen Gray Preview, OU=Mobile, O=WAS A SENDER, L=Sao Paulo, S=SP, C=BR" >/dev/null 2>&1
fi
FINAL_APK="$OUT_DIR/$APK_NAME"
"$BT/apksigner" sign \
  --ks "$KS" \
  --ks-pass "pass:$KS_PASS" \
  --ks-key-alias "$KS_ALIAS" \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --v3-signing-enabled true \
  --out "$FINAL_APK" \
  "$OUT_DIR/aligned.apk"
"$BT/apksigner" verify --print-certs "$FINAL_APK"

# 7. This preview is fully local and requires no runtime permissions.
PERMS="$("$BT/aapt2" dump permissions "$FINAL_APK" | grep -Eo 'android\.permission\.[A-Z_]+' | sort -u || true)"
if [ -n "$PERMS" ]; then
  echo "ERROR: preview APK must request no runtime permissions: $PERMS" >&2
  exit 1
fi
echo "PERMISSIONS_CHECK_OK (no runtime permissions)"

# 8. Verify no previous native activity or remote UI fallback was packaged.
python3 - "$FINAL_APK" "$ROOT/preview.html" "$ROOT/preview-tailwind.css" \
  "$ROOT/res/drawable-nodpi/was_logo.png" <<'PY'
import re, sys, zipfile
apk, html_path, css_path, logo_path = sys.argv[1:]
pat = re.compile(rb'WAS1(?:[- ]?[0-9A-Fa-f]){32}')
raw = open(apk, 'rb').read()
assert not pat.search(raw), 'ERRO: chave WAS1 real encontrada no APK bruto!'
for marker in (b'WAS_LICENSE_ADMIN_TOKEN', b'SUPABASE_SERVICE_ROLE_KEY', b'LICENSE_ADMIN_TOKEN='):
    assert marker not in raw, 'ERRO: marcador de segredo administrativo no APK!'
with zipfile.ZipFile(apk) as zf:
    names = set(zf.namelist())
    for path in ('assets/preview.html', 'assets/preview-tailwind.css',
                 'assets/res/drawable-nodpi/was_logo.png', 'classes.dex'):
        assert path in names, f'ERRO: recurso do preview nao empacotado: {path}'
    assert zf.read('assets/preview.html') == open(html_path, 'rb').read(), \
        'ERRO: o HTML empacotado nao corresponde ao preview atual'
    assert zf.read('assets/preview-tailwind.css') == open(css_path, 'rb').read(), \
        'ERRO: o CSS empacotado nao corresponde ao CSS local do preview'
    assert zf.read('assets/res/drawable-nodpi/was_logo.png') == open(logo_path, 'rb').read(), 'ERRO: logo do preview divergente'
    dex = zf.read('classes.dex')
    assert b'PreviewPackageActivity' in dex, 'ERRO: entrada WebView do preview ausente'
    assert b'MainActivity' not in dex, 'ERRO: atividade nativa anterior incluída no APK'
    for info in zf.infolist():
        low = info.filename.lower()
        assert 'keygen.exe' not in low and 'license.dat' not in low and 'issued.dat' not in low, low
        data = zf.read(info.filename)
        assert not pat.search(data), f'ERRO: chave WAS1 encontrada em {info.filename}!'
print('PREVIEW_PACKAGE_OK (exact preview HTML, local CSS/logo, no legacy activity, no network permission)')
PY

sha256sum "$FINAL_APK" | awk -v n="$APK_NAME" '{print toupper($1) "  " n}' > "$FINAL_APK.sha256"
ls -lh "$FINAL_APK" "$FINAL_APK.sha256"
cat "$FINAL_APK.sha256"
