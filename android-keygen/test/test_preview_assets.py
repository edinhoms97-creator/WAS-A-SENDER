#!/usr/bin/env python3
"""Check that Android and preview image resources resolve before packaging."""

from pathlib import Path
import re
import struct
import xml.etree.ElementTree as ET


ROOT = Path(__file__).resolve().parents[1]
PREVIEW = ROOT / "preview.html"
LOGO = ROOT / "res" / "drawable-nodpi" / "was_logo.png"


def png_size(path: Path):
    data = path.read_bytes()
    if len(data) < 24 or data[:8] != b"\x89PNG\r\n\x1a\n":
        raise AssertionError(f"Invalid PNG asset: {path.relative_to(ROOT)}")
    if data[12:16] != b"IHDR":
        raise AssertionError(f"PNG has no IHDR header: {path.relative_to(ROOT)}")
    return struct.unpack(">II", data[16:24])


def main():
    assert PREVIEW.is_file(), "Android preview file is missing"
    markup = PREVIEW.read_text(encoding="utf-8")
    image_tags = re.findall(r"<img\b[^>]*>", markup, flags=re.IGNORECASE)
    sources = []
    for tag in image_tags:
        match = re.search(r"\bsrc\s*=\s*['\"]([^'\"]+)['\"]", tag, flags=re.IGNORECASE)
        assert match, f"Preview image has no source: {tag}"
        sources.append(match.group(1))
    assert len(sources) == 2, f"Expected two logo slots, got {sources!r}"
    for source in sources:
        assert source and not source.startswith(("http://", "https://", "/")), source
        asset = (PREVIEW.parent / source).resolve()
        assert asset.is_relative_to(ROOT.resolve()), f"Image path escapes Android project: {source}"
        assert asset.is_file(), f"Broken preview image reference: {source}"
        assert png_size(asset) == (897, 897), f"Unexpected logo dimensions: {source}"

    ui_kit = (ROOT / "src" / "com" / "wasasender" / "keygen" / "UiKit.java").read_text(encoding="utf-8")
    assert "R.drawable.was_logo" in ui_kit, "Native app does not use the packaged logo drawable"
    assert png_size(LOGO) == (897, 897), "Packaged Android logo is invalid"

    java_sources = list((ROOT / "src").rglob("*.java"))
    source_text = "\n".join(path.read_text(encoding="utf-8") for path in java_sources)
    drawable_names = {
        path.stem
        for path in (ROOT / "res").rglob("*")
        if path.is_file() and path.parent.name.startswith("drawable")
    }
    drawable_refs = set(re.findall(r"(?<!android\.)\bR\.drawable\.([A-Za-z0-9_]+)", source_text))
    missing_drawables = drawable_refs - drawable_names
    assert not missing_drawables, f"Missing Android drawable resources: {sorted(missing_drawables)}"
    for icon_name in ("ic_nav_home", "ic_nav_online", "ic_nav_history", "ic_nav_settings"):
        icon_path = ROOT / "res" / "drawable" / (icon_name + ".xml")
        assert icon_path.is_file(), f"Missing native navigation icon: {icon_name}"
        assert icon_name in drawable_refs, f"Unreferenced native navigation icon: {icon_name}"

    for xml_path in (ROOT / "res").rglob("*.xml"):
        ET.parse(xml_path)
    for png_path in (ROOT / "res").rglob("*.png"):
        png_size(png_path)

    print("ANDROID_IMAGE_ASSETS_OK (preview logo slots, native logo, launcher PNGs, XML resources)")


if __name__ == "__main__":
    main()
