#!/usr/bin/env python3
"""Audit the visual reference assets and keep the production Android entry native."""

from html.parser import HTMLParser
from pathlib import Path
import json
import re
import struct
import xml.etree.ElementTree as ET


ROOT = Path(__file__).resolve().parents[1]
PREVIEW = ROOT / "preview.html"
TAILWIND_CSS = ROOT / "preview-tailwind.css"
LOGO = ROOT / "res" / "drawable-nodpi" / "was_logo.png"
MANIFEST = ROOT / "AndroidManifest.xml"
BUILD_SCRIPT = ROOT / "build.sh"
PACKAGE_JSON = ROOT / "package.json"
PACKAGE_LOCK = ROOT / "package-lock.json"
TAILWIND_INPUT = ROOT / "preview-tailwind.input.css"
PREVIEW_THEME = ROOT / "preview-res" / "values" / "styles.xml"
ANDROID_NS = "{http://schemas.android.com/apk/res/android}"


class PreviewAssets(HTMLParser):
    def __init__(self):
        super().__init__()
        self.refs = []

    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        if tag == "img" and attrs.get("src"):
            self.refs.append(attrs["src"])
        elif tag == "link" and attrs.get("href"):
            self.refs.append(attrs["href"])
        elif tag == "script" and attrs.get("src"):
            self.refs.append(attrs["src"])


def png_size(path: Path):
    data = path.read_bytes()
    if len(data) < 24 or data[:8] != b"\x89PNG\r\n\x1a\n":
        raise AssertionError(f"Invalid PNG asset: {path.relative_to(ROOT)}")
    if data[12:16] != b"IHDR":
        raise AssertionError(f"PNG has no IHDR header: {path.relative_to(ROOT)}")
    return struct.unpack(">II", data[16:24])


def main():
    assert PREVIEW.is_file(), "The current gray preview HTML is missing"
    assert TAILWIND_CSS.is_file(), "The local preview Tailwind stylesheet is missing"
    assert MANIFEST.is_file(), "The Android manifest is missing"
    assert BUILD_SCRIPT.is_file(), "The Android build entry is missing"
    assert PACKAGE_JSON.is_file() and PACKAGE_LOCK.is_file(), "Pinned Tailwind CSS build inputs are missing"
    assert TAILWIND_INPUT.is_file(), "Tailwind input stylesheet is missing"
    assert PREVIEW_THEME.is_file(), "Preview-only Android theme is missing"

    package = json.loads(PACKAGE_JSON.read_text(encoding="utf-8"))
    lock = json.loads(PACKAGE_LOCK.read_text(encoding="utf-8"))
    assert package.get("devDependencies", {}).get("tailwindcss") == "3.4.17", \
        "Preview Tailwind version must stay pinned"
    assert lock.get("packages", {}).get("node_modules/tailwindcss", {}).get("version") == "3.4.17", \
        "Tailwind lockfile does not pin the preview CSS generator"

    markup = PREVIEW.read_text(encoding="utf-8")
    css = TAILWIND_CSS.read_text(encoding="utf-8")
    tailwind_input = TAILWIND_INPUT.read_text(encoding="utf-8")
    assert all(token in tailwind_input for token in (
        "@tailwind base;", "@tailwind components;", "@tailwind utilities;"
    )), "Tailwind input must generate the preview's local utility stylesheet"
    assert "tailwindcss v3.4.17" in css, "Generated stylesheet does not match the pinned Tailwind release"
    assert '<link rel="stylesheet" href="preview-tailwind.css"' in markup, \
        "The preview must use its packaged local stylesheet"
    assert "tailwindcss.min.js" not in markup and "gstatic.com" not in markup, \
        "The preview must not fall back to a remote Tailwind runtime"
    assert not re.search(
        r"(?:@import\s+[^;]*https?://|url\(\s*[^)]*https?://)",
        css,
        flags=re.IGNORECASE,
    ), "The packaged stylesheet must not load external resources"

    refs = PreviewAssets()
    refs.feed(markup)
    logo_refs = re.findall(r'<img\b[^>]*\bsrc="([^"]+\.png)"', markup, flags=re.IGNORECASE)
    assert len(logo_refs) == 2, f"Expected two logo slots, got {logo_refs!r}"
    for ref in set(refs.refs + logo_refs):
        assert not ref.startswith(("http://", "https://", "//", "/")), \
            f"External or absolute preview dependency is forbidden: {ref}"
        asset = (PREVIEW.parent / ref).resolve()
        assert asset.is_relative_to(ROOT.resolve()), f"Preview asset escapes project: {ref}"
        assert asset.is_file(), f"Broken preview reference: {ref}"
    assert png_size(LOGO) == (897, 897), "The preview logo is invalid"

    for token in (
        "--background: #050505",
        "--card: #0F0F10",
        "--border: #2A2B2B",
        "--primary: #C8CACA",
        "--primary-foreground: #0D0D0D",
        "#B6B8B8",
        "#909292",
    ):
        assert token in markup, f"Gray preview design token is missing: {token}"
    for screen in (
        "1. Bloqueio (PIN)",
        "2. Importar Lote",
        "3. Início / Gerar",
        "4. Licenças Online",
        "5. Histórico",
        "6. Ajustes & Cofre",
    ):
        assert screen in markup, f"Preview screen missing from reference: {screen}"
    for component in (
        ".phone-shell", ".phone-screen", ".spot-card", ".spot-card-glow", ".spot-btn-primary"
    ):
        assert component in markup, f"Preview component missing: {component}"

    manifest = ET.parse(MANIFEST).getroot()
    assert manifest.get("package") == "com.wasasender.keygen", \
        "The visual reference must not replace the production app ID"
    app = manifest.find("application")
    assert app is not None
    launcher = None
    for activity in app.findall("activity"):
        filters = activity.findall("intent-filter")
        if any(
            f.find("action").get(ANDROID_NS + "name") == "android.intent.action.MAIN"
            and any(c.get(ANDROID_NS + "name") == "android.intent.category.LAUNCHER"
                    for c in f.findall("category"))
            for f in filters
            if f.find("action") is not None
        ):
            launcher = activity.get(ANDROID_NS + "name")
    assert launcher == ".MainActivity", f"Production app must launch native MainActivity, got {launcher!r}"
    assert app.get(ANDROID_NS + "icon") == "@drawable/was_logo", \
        "The production launcher icon must use the updated logo"
    assert app.get(ANDROID_NS + "roundIcon") == "@drawable/was_logo", \
        "The rounded production launcher icon must use the updated logo"
    assert app.get(ANDROID_NS + "theme") == "@style/WasKeygenTheme"
    assert any(
        item.get(ANDROID_NS + "name") == "android.permission.INTERNET"
        for item in manifest.findall("uses-permission")
    ), "The native app needs INTERNET for its existing online license flow"

    preview_theme = ET.parse(PREVIEW_THEME).getroot()
    assert any(item.get("name") == "PreviewPackageTheme"
               for item in preview_theme.findall("style")), \
        "The HTML reference's preview-only theme is missing"
    native_theme = ET.parse(ROOT / "res" / "values" / "styles.xml").getroot()
    assert any(item.get("name") == "WasKeygenTheme"
               for item in native_theme.findall("style")), \
        "The production native theme is missing"

    build = BUILD_SCRIPT.read_text(encoding="utf-8")
    assert 'find "$ROOT/src/com/wasasender/keygen" -maxdepth 1 -type f -name \'*.java\' -print | sort >' in build, \
        "The native build must compile the production Java sources"
    assert 'if grep -q \'/preview/\' "$OUT_DIR/sources.txt"; then' in build, \
        "Preview-only Java sources must be excluded from the production APK"
    assert 'cp "$ROOT/preview.html" "$OUT_DIR/assets/preview.html"' not in build, \
        "The HTML simulator must not be packaged as the production app"
    assert '"$ROOT/src/com/wasasender/keygen/preview/PreviewPackageActivity.java"' not in build, \
        "The WebView simulator must not be the production APK entry"
    assert "OFFICIAL_NATIVE_APK_OK" in build, \
        "The production build must verify its native app identity"

    for xml_path in (ROOT / "preview-res").rglob("*.xml"):
        ET.parse(xml_path)

    print("NATIVE_SKIN_REFERENCE_OK (preview remains reference; production launches native MainActivity with updated logo)")


if __name__ == "__main__":
    main()
