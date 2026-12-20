#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
OUT_DIR="${OUT_DIR:-$ROOT/build}"
APK_NAME="${APK_NAME:-WAS-A-SENDER-Keygen.apk}"
VERSION_CODE="${VERSION_CODE:-3}"
VERSION_NAME="${VERSION_NAME:-1.2.1}"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"

if [[ -z "$SDK" || ! -d "$SDK" ]]; then
  echo "ERROR: ANDROID_SDK_ROOT / ANDROID_HOME nao encontrado." >&2
  exit 1
fi
if [[ ! -d "$SDK/build-tools" || ! -d "$SDK/platforms" ]]; then
  echo "ERROR: Android SDK sem build-tools ou platforms: $SDK" >&2
  exit 1
fi

BUILD_TOOLS_VER="$(find "$SDK/build-tools" -mindepth 1 -maxdepth 1 -type d -printf '%f\n' | sort -V | tail -n 1)"
if [[ -z "$BUILD_TOOLS_VER" ]]; then
  echo "ERROR: nenhuma versao de Android build-tools encontrada em $SDK/build-tools" >&2
  exit 1
fi
BT="$SDK/build-tools/$BUILD_TOOLS_VER"
PLATFORM_DIR=""
for api in 35 34 36; do
  if [[ -f "$SDK/platforms/android-$api/android.jar" ]]; then
    PLATFORM_DIR="$SDK/platforms/android-$api"
    break
  fi
done
if [[ -z "$PLATFORM_DIR" ]]; then
  PLATFORM_DIR="$(find "$SDK/platforms" -mindepth 1 -maxdepth 1 -type d -name 'android-*' -print | sort -V | tail -n 1)"
fi
if [[ -z "$PLATFORM_DIR" || ! -f "$PLATFORM_DIR/android.jar" ]]; then
  echo "ERROR: nenhuma plataforma Android com android.jar encontrada em $SDK/platforms" >&2
  exit 1
fi
ANDROID_JAR="$PLATFORM_DIR/android.jar"
for tool in aapt2 d8 zipalign apksigner; do
  if [[ ! -x "$BT/$tool" ]]; then
    echo "ERROR: ferramenta Android ausente: $BT/$tool" >&2
    exit 1
  fi
done
for tool in javac keytool python3 zip sha256sum; do
  if ! command -v "$tool" >/dev/null 2>&1; then
    echo "ERROR: ferramenta necessaria ausente no PATH: $tool" >&2
    exit 1
  fi
done

echo "Android SDK: build-tools=$BUILD_TOOLS_VER platform=$(basename "$PLATFORM_DIR")"
echo "Target app: com.wasasender.keygen / version $VERSION_NAME ($VERSION_CODE)"

rm -rf "$OUT_DIR"
mkdir -p "$OUT_DIR/gen" "$OUT_DIR/obj" "$OUT_DIR/dex"

# 1. Compilar exclusivamente os recursos nativos do app oficial.
"$BT/aapt2" compile --dir "$ROOT/res" -o "$OUT_DIR/res.zip"

# 2. Gerar o APK base com o manifest nativo e a versao do app.
"$BT/aapt2" link \
  -o "$OUT_DIR/base.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$ROOT/AndroidManifest.xml" \
  --java "$OUT_DIR/gen" \
  --min-sdk-version 23 \
  --target-sdk-version 34 \
  --version-code "$VERSION_CODE" \
  --version-name "$VERSION_NAME" \
  --auto-add-overlay \
  "$OUT_DIR/res.zip"

# 3. Gerar somente a configuracao publica do Supabase (nunca token admin/service_role).
mkdir -p "$OUT_DIR/gen/com/wasasender/keygen"
python3 "$ROOT/generate_api_config.py" "$OUT_DIR/gen/com/wasasender/keygen/LicenseApiConfig.java"

# 4. Compilar as classes nativas do app. O subpacote preview e deliberadamente excluido.
find "$ROOT/src/com/wasasender/keygen" -maxdepth 1 -type f -name '*.java' -print | sort > "$OUT_DIR/sources.txt"
find "$OUT_DIR/gen" -type f -name '*.java' -print | sort >> "$OUT_DIR/sources.txt"
if grep -q '/preview/' "$OUT_DIR/sources.txt"; then
  echo "ERROR: fonte de preview foi incluida na compilacao nativa." >&2
  exit 1
fi
javac \
  -source 8 -target 8 -Xlint:-options \
  -encoding UTF-8 \
  -classpath "$ANDROID_JAR" \
  -d "$OUT_DIR/obj" \
  @"$OUT_DIR/sources.txt"

# 5. Converter bytecode nativo para DEX.
find "$OUT_DIR/obj" -type f -name '*.class' -print | sort > "$OUT_DIR/classes.txt"
mapfile -t CLASSES < "$OUT_DIR/classes.txt"
if [[ ${#CLASSES[@]} -eq 0 ]]; then
  echo "ERROR: nenhuma classe Java foi compilada." >&2
  exit 1
fi
"$BT/d8" \
  --release \
  --min-api 23 \
  --lib "$ANDROID_JAR" \
  --output "$OUT_DIR/dex" \
  "${CLASSES[@]}"

# 6. Empacotar apenas o APK de recursos e as classes dex nativas (sem assets HTML/preview).
cp "$OUT_DIR/base.apk" "$OUT_DIR/unaligned.apk"
(cd "$OUT_DIR/dex" && zip -q -j "$OUT_DIR/unaligned.apk" classes*.dex)

# 7. Alinhar e assinar o APK.
"$BT/zipalign" -p -f 4 "$OUT_DIR/unaligned.apk" "$OUT_DIR/aligned.apk"
KS="${KEYSTORE_PATH:-$OUT_DIR/ephemeral-release.p12}"
KS_PASS="${KEYSTORE_PASS:-was-keygen-sign-$(head -c 16 /dev/urandom | od -An -tx1 | tr -d ' \n')}"
KS_ALIAS="${KEYSTORE_ALIAS:-waskeygen}"
if [[ ! -f "$KS" ]]; then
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
"$BT/apksigner" verify --print-certs "$FINAL_APK"

# 8. Inspecionar o manifest binario do APK: deve abrir diretamente na MainActivity oficial.
BADGING="$("$BT/aapt2" dump badging "$FINAL_APK")"
if ! grep -Eq "^package: name='com\\.wasasender\\.keygen'([[:space:]]|$)" <<< "$BADGING"; then
  echo "ERROR: applicationId do APK nao e com.wasasender.keygen." >&2
  printf '%s\n' "$BADGING" >&2
  exit 1
fi
LAUNCHER_LINE="$(grep '^launchable-activity:' <<< "$BADGING" || true)"
if ! grep -Fq "launchable-activity: name='com.wasasender.keygen.MainActivity'" <<< "$BADGING"; then
  echo "ERROR: o launcher do APK nao e com.wasasender.keygen.MainActivity." >&2
  printf '%s\n' "$BADGING" >&2
  exit 1
fi
printf 'APK_IDENTITY_OK applicationId=com.wasasender.keygen launcher=com.wasasender.keygen.MainActivity\n'
printf '%s\n' "$LAUNCHER_LINE"

PERMS="$("$BT/aapt2" dump permissions "$FINAL_APK" | grep -Eo 'android\.permission\.[A-Z_]+' | sort -u || true)"
if [[ "$PERMS" != "android.permission.INTERNET" ]]; then
  echo "ERROR: APK deve solicitar somente android.permission.INTERNET: ${PERMS:-nenhuma}" >&2
  exit 1
fi
echo "PERMISSIONS_CHECK_OK (only INTERNET)"

# 9. Garantir que o APK e nativo, sem telas/assets do preview ou dados privados de licenca.
python3 - "$FINAL_APK" <<'PY'
import re
import sys
import zipfile

apk = sys.argv[1]
raw = open(apk, "rb").read()
key_pattern = re.compile(rb"WAS1(?:[- ]?[0-9A-Fa-f]){32}")
assert not key_pattern.search(raw), "ERRO DE SEGURANCA: chave encontrada no APK bruto!"
for marker in (
    b"WAS_LICENSE_ADMIN_TOKEN",
    b"SUPABASE_SERVICE_ROLE_KEY",
    b"LICENSE_ADMIN_TOKEN=",
):
    assert marker not in raw, f"ERRO DE SEGURANCA: marcador administrativo no APK: {marker!r}"

preview_markers = (
    b"PreviewPackageActivity",
    b"Preview das Telas",
    "Galeria (Todas)".encode("utf-8"),
    "Simulador Interativo".encode("utf-8"),
    b"preview.html",
    b"preview-tailwind.css",
)
with zipfile.ZipFile(apk) as bundle:
    names = set(bundle.namelist())
    forbidden_names = [name for name in names if "preview" in name.lower()]
    assert not forbidden_names, f"Telas/arquivos de preview empacotados: {forbidden_names}"
    dex_entries = [name for name in names if re.fullmatch(r"classes(?:[0-9]+)?\.dex", name)]
    assert dex_entries, "APK sem classes DEX"
    dex = b"".join(bundle.read(name) for name in dex_entries)
    assert b"Lcom/wasasender/keygen/MainActivity;" in dex, "MainActivity nativa ausente do DEX"
    assert b"PreviewPackageActivity" not in dex, "atividade WebView do preview incluida no DEX"
    assert b"Lcom/wasasender/keygen/preview/" not in dex, "subpacote preview incluido no DEX"
    for marker in preview_markers:
        assert marker not in raw, f"Conteudo de preview no APK bruto: {marker!r}"
    for info in bundle.infolist():
        name = info.filename.lower()
        assert "keygen.exe" not in name and "license.dat" not in name and "issued.dat" not in name, name
        data = bundle.read(info.filename)
        assert not key_pattern.search(data), f"ERRO DE SEGURANCA: chave em {info.filename}!"
        for marker in preview_markers:
            assert marker not in data, f"Conteudo de preview em {info.filename}: {marker!r}"
print("OFFICIAL_NATIVE_APK_OK (official MainActivity; no preview/gallery/simulator assets; zero embedded license keys)")
PY

sha256sum "$FINAL_APK" | awk -v name="$APK_NAME" '{print toupper($1) "  " name}' > "$FINAL_APK.sha256"
ls -lh "$FINAL_APK" "$FINAL_APK.sha256"
cat "$FINAL_APK.sha256"
