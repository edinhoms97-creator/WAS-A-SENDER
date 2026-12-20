#!/usr/bin/env python3
"""Capture six real WAS Keygen Android screens on a disposable CI emulator.

The workflow builds a temporary QA APK from the current sources. It disables
FLAG_SECURE only in that temporary copy so emulator screenshots can be saved;
the production APK and application sources are not changed by this script.
All imported WAS1 values are synthetic and generated only inside the runner.
"""

from __future__ import annotations

import argparse
import hashlib
from pathlib import Path
import re
import subprocess
import time
import xml.etree.ElementTree as ET
import zipfile


PACKAGE = "com.wasasender.keygen"
BATCH_NAME = "was-keygen-screenshot-test.txt"
TEST_PIN = "0000"
TEST_SALT = bytes.fromhex("00112233445566778899aabbccddeeff")
TEST_ITERATIONS = 100_000


def adb(*args: str, input_bytes: bytes | None = None, binary: bool = False,
        timeout: int = 40) -> subprocess.CompletedProcess:
    completed = subprocess.run(
        ["adb", *map(str, args)],
        input=input_bytes,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        timeout=timeout,
        check=False,
    )
    if completed.returncode != 0:
        stderr = completed.stderr.decode("utf-8", errors="replace")[-1200:]
        raise RuntimeError(f"adb {' '.join(map(str, args[:4]))} failed: {stderr}")
    if not binary:
        completed.stdout = completed.stdout.decode("utf-8", errors="replace")
    return completed


def make_pin_preferences(path: Path) -> None:
    digest = hashlib.pbkdf2_hmac(
        "sha256", TEST_PIN.encode("ascii"), TEST_SALT, TEST_ITERATIONS, dklen=32
    ).hex()
    xml = (
        "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n"
        "<map>\n"
        f"    <string name=\"pin_salt\">{TEST_SALT.hex()}</string>\n"
        f"    <string name=\"pin_hash\">{digest}</string>\n"
        f"    <int name=\"pin_len\" value=\"{len(TEST_PIN)}\" />\n"
        f"    <int name=\"pin_iter\" value=\"{TEST_ITERATIONS}\" />\n"
        "</map>\n"
    )
    path.write_text(xml, encoding="utf-8")


def make_synthetic_batch(path: Path) -> None:
    with path.open("w", encoding="ascii", newline="\n") as stream:
        for index in range(2000):
            groups = (
                f"{index:08X}"
                f"{index ^ 0x5A5A5A5A:08X}"
                f"{index * 31 + 7:08X}"
                f"{0xCAFE0000 + index:08X}"
            )
            normalized = "WAS1" + groups
            canonical = "-".join(normalized[offset:offset + 4]
                                  for offset in range(0, len(normalized), 4))
            stream.write(canonical + "\n")


def install_debug_pin_preferences(preferences: Path) -> None:
    adb("shell", "run-as", PACKAGE, "mkdir", "-p", "shared_prefs")
    adb(
        "shell", "-T", "run-as", PACKAGE, "sh", "-c",
        "cat > shared_prefs/was_keygen_prefs.xml",
        input_bytes=preferences.read_bytes(), binary=True,
    )
    adb("shell", "run-as", PACKAGE, "ls", "shared_prefs/was_keygen_prefs.xml")


def hierarchy() -> ET.Element:
    adb("shell", "uiautomator", "dump", "/sdcard/window.xml", timeout=40)
    raw = adb("shell", "cat", "/sdcard/window.xml").stdout
    start = raw.find("<?xml")
    if start < 0:
        start = raw.find("<hierarchy")
    if start < 0:
        raise RuntimeError("Could not read Android UI hierarchy")
    return ET.fromstring(raw[start:])


def matching_node(root: ET.Element, query: str, exact: bool = False,
                  content_description: bool = False) -> tuple[ET.Element, dict[ET.Element, ET.Element]] | None:
    parents: dict[ET.Element, ET.Element] = {}
    for parent in root.iter():
        for child in parent:
            parents[child] = parent

    candidates = []
    for node in root.iter("node"):
        values = []
        if not content_description and node.attrib.get("text"):
            values.append(node.attrib["text"])
        if node.attrib.get("content-desc"):
            values.append(node.attrib["content-desc"])
        if any((value == query) if exact else (query in value) for value in values):
            candidates.append(node)

    def click_target(node: ET.Element) -> ET.Element:
        current = node
        while current in parents:
            if current.attrib.get("clickable") == "true":
                return current
            current = parents[current]
        return node

    candidates.sort(key=lambda node: 0 if click_target(node).attrib.get("clickable") == "true" else 1)
    for node in candidates:
        target = click_target(node)
        bounds = target.attrib.get("bounds", "")
        if re.fullmatch(r"\[-?\d+,-?\d+\]\[-?\d+,-?\d+\]", bounds):
            return target, parents
    return None


def has_text(query: str, exact: bool = False) -> bool:
    root = hierarchy()
    return matching_node(root, query, exact=exact) is not None


def wait_for_text(query: str, exact: bool = False, timeout: int = 60) -> None:
    deadline = time.time() + timeout
    while time.time() < deadline:
        if has_text(query, exact=exact):
            return
        time.sleep(1)
    raise RuntimeError(f"Timed out waiting for Android UI text: {query}")


def tap_text(query: str, exact: bool = False, timeout: int = 30,
             content_description: bool = False) -> None:
    deadline = time.time() + timeout
    while time.time() < deadline:
        root = hierarchy()
        found = matching_node(root, query, exact=exact,
                              content_description=content_description)
        if found is not None:
            node, _ = found
            numbers = [int(value) for value in re.findall(r"-?\d+", node.attrib["bounds"])]
            x = (numbers[0] + numbers[2]) // 2
            y = (numbers[1] + numbers[3]) // 2
            adb("shell", "input", "tap", str(x), str(y))
            time.sleep(0.35)
            return
        time.sleep(1)
    raise RuntimeError(f"Could not tap Android UI text: {query}")


def capture(path: Path) -> None:
    result = adb("exec-out", "screencap", "-p", binary=True, timeout=30)
    data = result.stdout
    if not data.startswith(b"\x89PNG\r\n\x1a\n"):
        raise RuntimeError("Emulator did not return a valid PNG screenshot")
    path.write_bytes(data)
    print(f"Captured {path.name} ({len(data)} bytes)")


def wait_until_home() -> None:
    wait_for_text("Gerar próxima chave", timeout=90)


def select_test_batch() -> None:
    file_name = BATCH_NAME
    # DocumentsUI may show Recent first; use that if the pushed test file appears there.
    if not has_text(file_name, exact=True):
        # Open the provider/root list, then choose Downloads.
        opened = False
        for description in ("Show roots", "Show navigation drawer", "Open navigation drawer"):
            try:
                tap_text(description, exact=True, timeout=3, content_description=True)
                opened = True
                break
            except RuntimeError:
                pass
        if opened or has_text("Downloads", exact=True):
            wait_for_text("Downloads", exact=True, timeout=20)
            tap_text("Downloads", exact=True, timeout=10)
        else:
            # Some DocumentsUI versions begin at Downloads without a side drawer.
            tap_text("Downloads", exact=True, timeout=10)
    wait_for_text(file_name, exact=True, timeout=30)
    tap_text(file_name, exact=True, timeout=10)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--apk", required=True, type=Path)
    parser.add_argument("--out", required=True, type=Path)
    args = parser.parse_args()
    if not args.apk.is_file():
        raise FileNotFoundError(args.apk)

    args.out.mkdir(parents=True, exist_ok=True)
    work = args.out / "_qa-data"
    work.mkdir(exist_ok=True)
    preferences = work / "was_keygen_prefs.xml"
    batch = work / BATCH_NAME
    make_pin_preferences(preferences)
    make_synthetic_batch(batch)

    adb("wait-for-device", timeout=120)
    adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
    adb("shell", "wm", "dismiss-keyguard")
    adb("install", "-r", str(args.apk), timeout=120)
    adb("shell", "pm", "clear", PACKAGE)
    install_debug_pin_preferences(preferences)
    adb("shell", "mkdir", "-p", "/sdcard/Download")
    adb("push", str(batch), f"/sdcard/Download/{BATCH_NAME}", timeout=60)
    adb("shell", "am", "start", "-n", f"{PACKAGE}/.MainActivity")
    time.sleep(3)

    capture(args.out / "01-pin.png")
    for digit in TEST_PIN:
        tap_text(digit, exact=True)
    wait_for_text("Importar Lote", timeout=60)
    time.sleep(1)
    capture(args.out / "02-importar-lote.png")

    tap_text("Selecionar Keygen.exe", exact=False, timeout=30)
    select_test_batch()
    wait_until_home()
    time.sleep(2)
    tap_text("Gerar próxima chave", exact=False, timeout=30)
    wait_for_text("ÚLTIMA EMITIDA", exact=False, timeout=30)
    time.sleep(1)
    capture(args.out / "03-inicio-gerar.png")

    tap_text("Online", exact=True, timeout=20)
    wait_for_text("Endpoint Supabase", timeout=20)
    time.sleep(1)
    capture(args.out / "04-licencas-online.png")

    tap_text("Histórico", exact=True, timeout=20)
    wait_for_text("Histórico", exact=True, timeout=20)
    time.sleep(1)
    capture(args.out / "05-historico.png")

    tap_text("Ajustes", exact=True, timeout=20)
    wait_for_text("Backup de emitidas", timeout=20)
    time.sleep(1)
    capture(args.out / "06-ajustes.png")

    (args.out / "LEIA-ME.txt").write_text(
        "Capturas das seis telas do WAS Keygen Android, feitas em emulador a partir do "
        "código atual da branch.\n\n"
        "A compilação foi temporariamente marcada como debuggable e FLAG_SECURE foi "
        "desativado somente na cópia QA, para permitir as capturas. A interface visual "
        "é a do app atual; nenhum desses ajustes foi aplicado ao APK oficial.\n"
        "O lote e a chave WAS1 exibidos são dados sintéticos de teste, gerados dentro "
        "do runner descartável; não são licenças reais.\n",
        encoding="utf-8",
    )
    zip_path = args.out / "WAS-Keygen-Android-Screenshots.zip"
    with zipfile.ZipFile(zip_path, "w", compression=zipfile.ZIP_DEFLATED) as archive:
        for path in sorted(args.out.glob("*.png")):
            archive.write(path, path.name)
        archive.write(args.out / "LEIA-ME.txt", "LEIA-ME.txt")
    print(f"SCREENSHOTS_READY {zip_path} ({zip_path.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
