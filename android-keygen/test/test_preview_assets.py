#!/usr/bin/env python3
"""Audit the gray HTML preview and prove that it is the Android package entry."""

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
ACTIVITY = ROOT / "src" / "com" / "wasasender" / "keygen" / "preview" / "PreviewPackageActivity.java"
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
    assert ACTIVITY.is_file(), "The Android WebView entry activity is missing"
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
    assert all(token in tailwind_input for token in ("@tailwind base;", "@tailwind components;", "@tailwind utilities;")), \
        "Tailwind input must generate the preview's local utility stylesheet"
    assert "tailwindcss v3.4.17" in css, "Generated stylesheet does not match the pinned Tailwind release"
    assert '<link rel="stylesheet" href="preview-tailwind.css"' in markup, \
        "The preview must use its packaged local stylesheet"
    assert "tailwindcss.min.js" not in markup and "gstatic.com" not in markup, \
        "The preview must not fall back to a remote Tailwind runtime"
    assert not re.search(r"(?:@import\s+[^;]*https?://|url\(\s*[^)]*https?://)", css, flags=re.IGNORECASE), \
        "The packaged stylesheet must not load external resources"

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
        assert screen in markup, f"Preview screen missing from packaged source: {screen}"
    for component in (".phone-shell", ".phone-screen", ".spot-card", ".spot-card-glow", ".spot-btn-primary"):
        assert component in markup, f"Preview component missing: {component}"

    manifest = ET.parse(MANIFEST).getroot()
    assert manifest.get("package") == "com.wasasender.keygen.preview", \
        "Preview APK must use its own app ID instead of replacing the previous app"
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
    assert launcher == ".PreviewPackageActivity", f"Unexpected app entry: {launcher!r}"
    assert app.get(ANDROID_NS + "icon") == "@drawable/was_logo", \
        "The launcher icon must use the preview's packaged logo"
    theme = ET.parse(PREVIEW_THEME).getroot()
    assert any(item.get("name") == "PreviewPackageTheme" for item in theme.findall("style")), \
        "Preview-only gray Android theme is missing"
    assert not any(
        item.get(ANDROID_NS + "name") == "android.permission.INTERNET"
        for item in manifest.findall("uses-permission")
    ), "Preview APK should not need runtime network access"

    activity = ACTIVITY.read_text(encoding="utf-8")
    assert 'webView.loadUrl("file:///android_asset/preview.html")' in activity, \
        "The WebView must launch the packaged preview HTML directly"
    assert "settings.setBlockNetworkLoads(true)" in activity, \
        "The preview WebView must not load remote UI fallback assets"

    build = BUILD_SCRIPT.read_text(encoding="utf-8")
    for exact_copy in (
        'cp "$ROOT/preview.html" "$OUT_DIR/assets/preview.html"',
        'cp "$ROOT/preview-tailwind.css" "$OUT_DIR/assets/preview-tailwind.css"',
        'cp "$ROOT/res/drawable-nodpi/was_logo.png"',
        '"$ROOT/src/com/wasasender/keygen/preview/PreviewPackageActivity.java"',
    ):
        assert exact_copy in build, f"Build does not use the current preview input: {exact_copy}"
    assert 'find "$ROOT/src"' not in build, "Legacy app Java sources must not enter the preview APK"
    assert "MainActivity.java" not in build, "Legacy MainActivity must not be used as a package fallback"
    assert "generate_api_config.py" not in build, "Preview package must not depend on old API config generation"
    assert "rm -rf \"$OUT_DIR\"" in build, "Build must discard prior package output/cache"

    for xml_path in (ROOT / "preview-res").rglob("*.xml"):
        ET.parse(xml_path)

    print("GRAY_PREVIEW_PACKAGE_OK (exact preview HTML, local Tailwind CSS/logo, WebView-only entry)")


if __name__ == "__main__":
    main()
