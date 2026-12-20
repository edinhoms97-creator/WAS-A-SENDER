#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
OUT_DIR="${OUT_DIR:-$ROOT/build}"
APK_NAME="${APK_NAME:-WAS-A-SENDER-Keygen.apk}"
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
echo "Using build-tools=$BUILD_TOOLS_VER platform=$(basename "$PLATFORM_DIR")"

rm -rf "$OUT_DIR"
mkdir -p "$OUT_DIR/res_compiled" "$OUT_DIR/gen" "$OUT_DIR/obj" "$OUT_DIR/dex"

# 1. Compilar recursos
"$BT/aapt2" compile --dir "$ROOT/res" -o "$OUT_DIR/res.zip"

# 2. Linkar recursos e gerar R.java + APK base
"$BT/aapt2" link \
  -o "$OUT_DIR/base.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$ROOT/AndroidManifest.xml" \
  --java "$OUT_DIR/gen" \
  --min-sdk-version 23 \
  --target-sdk-version 34 \
  --version-code 2 \
  --version-name "1.1.0" \
  --auto-add-overlay \
  "$OUT_DIR/res.zip"

# 3. Gerar configuracao publica Supabase (URL + anon/publishable; nunca o token admin)
mkdir -p "$OUT_DIR/gen/com/wasasender/keygen"
python3 "$ROOT/generate_api_config.py" "$OUT_DIR/gen/com/wasasender/keygen/LicenseApiConfig.java"

# 4. Compilar fontes Java (compativel com Android API 23+)
find "$ROOT/src" "$OUT_DIR/gen" -name '*.java' > "$OUT_DIR/sources.txt"
javac \
  -source 8 -target 8 -Xlint:-options \
  -encoding UTF-8 \
  -classpath "$ANDROID_JAR" \
  -d "$OUT_DIR/obj" \
  @"$OUT_DIR/sources.txt"

# 5. Converter bytecode para DEX
find "$OUT_DIR/obj" -name '*.class' > "$OUT_DIR/classes.txt"
mapfile -t CLASSES < "$OUT_DIR/classes.txt"
"$BT/d8" \
  --release \
  --min-api 23 \
  --lib "$ANDROID_JAR" \
  --output "$OUT_DIR/dex" \
  "${CLASSES[@]}"

# 6. Empacotar classes.dex no APK
cp "$OUT_DIR/base.apk" "$OUT_DIR/unaligned.apk"
(cd "$OUT_DIR/dex" && zip -q -j "$OUT_DIR/unaligned.apk" classes*.dex)

# 7. Alinhar (zipalign)
"$BT/zipalign" -p -f 4 "$OUT_DIR/unaligned.apk" "$OUT_DIR/aligned.apk"

# 8. Assinar (v1 + v2 + v3)
KS="${KEYSTORE_PATH:-$OUT_DIR/ephemeral-release.p12}"
KS_PASS="${KEYSTORE_PASS:-was-keygen-sign-$(head -c 16 /dev/urandom | od -An -tx1 | tr -d ' \n')}"
KS_ALIAS="${KEYSTORE_ALIAS:-waskeygen}"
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
    -dname "CN=WAS Keygen, OU=Mobile, O=WAS A SENDER, L=Sao Paulo, S=SP, C=BR" >/dev/null 2>&1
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

# 9. Verificar assinatura, permissoes e ausencia de chaves no APK
"$BT/apksigner" verify --print-certs "$FINAL_APK"
PERMS="$("$BT/aapt2" dump permissions "$FINAL_APK" | grep -Eo 'android\.permission\.[A-Z_]+' | sort -u || true)"
if [ "$PERMS" != "android.permission.INTERNET" ]; then
  echo "ERROR: APK deve solicitar somente android.permission.INTERNET: ${PERMS:-nenhuma}" >&2
  exit 1
fi
echo "PERMISSIONS_CHECK_OK (only INTERNET)"

python3 - "$FINAL_APK" <<'PY'
import re, sys, zipfile
apk = sys.argv[1]
pat = re.compile(rb'WAS1(?:[- ]?[0-9A-Fa-f]){32}')
raw = open(apk, 'rb').read()
assert not pat.search(raw), 'ERRO DE SEGURANCA: chave encontrada no APK bruto!'
for marker in (b'WAS_LICENSE_ADMIN_TOKEN', b'SUPABASE_SERVICE_ROLE_KEY', b'LICENSE_ADMIN_TOKEN='):
    assert marker not in raw, 'ERRO DE SEGURANCA: marcador de segredo administrativo no APK!'
with zipfile.ZipFile(apk) as zf:
    for info in zf.infolist():
        low = info.filename.lower()
        assert 'keygen.exe' not in low and 'license.dat' not in low and 'issued.dat' not in low, low
        data = zf.read(info.filename)
        assert not pat.search(data), f'ERRO DE SEGURANCA: chave encontrada em {info.filename}!'
print('SECURITY_SCAN_OK (zero keys, zero Keygen.exe, zero license.dat)')
PY

sha256sum "$FINAL_APK" | awk -v n="$APK_NAME" '{print toupper($1) "  " n}' > "$FINAL_APK.sha256"
ls -lh "$FINAL_APK" "$FINAL_APK.sha256"
cat "$FINAL_APK.sha256"
