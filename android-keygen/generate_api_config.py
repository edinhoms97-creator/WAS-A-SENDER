#!/usr/bin/env python3
"""Generate the Android Keygen's public-only Supabase API configuration."""

import base64
import json
import os
import re
import sys
from urllib.parse import urlsplit


def fail(message: str) -> None:
    print(f"ERROR: {message}", file=sys.stderr)
    raise SystemExit(1)


def validate_url(value: str) -> str:
    value = value.strip()
    try:
        parsed = urlsplit(value)
        host = parsed.hostname or ""
        port = parsed.port
    except ValueError:
        fail("WAS_LICENSE_SUPABASE_URL must be a valid HTTPS Supabase project URL.")
    if (
        parsed.scheme.lower() != "https"
        or not re.fullmatch(r"[a-z0-9-]+\.supabase\.co", host.lower())
        or parsed.username is not None
        or parsed.password is not None
        or port not in (None, 443)
        or parsed.path not in ("", "/")
        or parsed.query
        or parsed.fragment
    ):
        fail("WAS_LICENSE_SUPABASE_URL must be the HTTPS URL of a Supabase project.")
    return f"https://{host.lower()}"


def validate_public_key(value: str) -> str:
    value = value.strip()
    if value.startswith("sb_secret_"):
        fail("Refusing to include a Supabase secret API key in the Android APK.")
    if value.startswith("sb_publishable_"):
        if not re.fullmatch(r"sb_publishable_[A-Za-z0-9_-]{16,}", value):
            fail("WAS_LICENSE_SUPABASE_ANON_KEY is not a valid publishable API key.")
        return value

    parts = value.split(".")
    if len(parts) != 3 or not all(parts):
        fail("Use only the public anon or publishable Supabase API key for Android.")
    try:
        payload = parts[1] + "=" * (-len(parts[1]) % 4)
        claims = json.loads(base64.urlsafe_b64decode(payload.encode("ascii")))
    except (ValueError, UnicodeError, json.JSONDecodeError):
        fail("WAS_LICENSE_SUPABASE_ANON_KEY is not a valid public anon API key.")
    if not isinstance(claims, dict) or claims.get("role") != "anon":
        fail("Refusing to include a non-public Supabase JWT key in the Android APK.")
    return value


def main() -> None:
    if len(sys.argv) != 2:
        fail("usage: generate_api_config.py OUTPUT.java")
    output = sys.argv[1]
    url = os.environ.get("WAS_LICENSE_SUPABASE_URL", "").strip()
    key = os.environ.get("WAS_LICENSE_SUPABASE_ANON_KEY", "").strip()
    if not url and not key:
        url = ""
        key = ""
        print("ONLINE_CONFIG=not-configured (online issue disabled; offline mode still works)")
    elif not url or not key:
        fail("Set both public build variables: WAS_LICENSE_SUPABASE_URL and WAS_LICENSE_SUPABASE_ANON_KEY.")
    else:
        url = validate_url(url)
        key = validate_public_key(key)
        print("ONLINE_CONFIG=public-only")

    with open(output, "w", encoding="utf-8", newline="\n") as source:
        source.write("package com.wasasender.keygen;\n\n")
        source.write("/** Generated at build time; contains only public Supabase connection settings. */\n")
        source.write("public final class LicenseApiConfig {\n")
        source.write(f'    public static final String SUPABASE_URL = "{url}";\n')
        source.write(f'    public static final String PUBLIC_API_KEY = "{key}";\n')
        source.write("    private LicenseApiConfig() { }\n")
        source.write("}\n")


if __name__ == "__main__":
    main()
