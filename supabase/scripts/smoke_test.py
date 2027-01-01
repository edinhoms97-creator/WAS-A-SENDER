#!/usr/bin/env python3
"""Deploy smoke test for both products: issue, activate, check expiry, then revoke.
Generated plaintext keys and SHA-256 hashes are intentionally never printed."""
import calendar
import hashlib
import json
import os
import sys
import urllib.error
import urllib.request
from datetime import datetime, timedelta, timezone

PLANS = {"T7": (7, 0), "M1": (0, 1), "M3": (0, 3), "M6": (0, 6), "M12": (0, 12)}
PRODUCTS = {"was": "WAS-", "macrodiv": "MCR-"}


def request_json(url, body, headers):
    data = json.dumps(body, separators=(",", ":")).encode("utf-8")
    request = urllib.request.Request(url, data=data, headers=headers, method="POST")
    with urllib.request.urlopen(request, timeout=20) as response:
        return json.loads(response.read().decode("utf-8"))


def parse_utc(value):
    if not isinstance(value, str):
        raise AssertionError("expected timestamp")
    parsed = datetime.fromisoformat(value.replace("Z", "+00:00"))
    if parsed.tzinfo is None:
        raise AssertionError("timestamp has no timezone")
    return parsed.astimezone(timezone.utc)


def expected_expiry(activated, plan):
    days, months = PLANS[plan]
    if days:
        return activated + timedelta(days=days)
    month_index = activated.year * 12 + activated.month - 1 + months
    year, month0 = divmod(month_index, 12)
    month = month0 + 1
    day = min(activated.day, calendar.monthrange(year, month)[1])
    return activated.replace(year=year, month=month, day=day)


def main():
    base = os.environ["WAS_LICENSE_SUPABASE_URL"].rstrip("/") + "/functions/v1"
    anon = os.environ["WAS_LICENSE_SUPABASE_ANON_KEY"]
    admin = os.environ["LICENSE_ADMIN_TOKEN"]
    public_headers = {"apikey": anon, "Content-Type": "application/json"}
    admin_headers = {**public_headers, "x-license-admin-token": admin}

    for product_code, key_prefix in PRODUCTS.items():
        other_product = "macrodiv" if product_code == "was" else "was"
        for plan, _duration in PLANS.items():
            key = None
            key_hash = None
            try:
                issued = request_json(
                    base + "/license-admin",
                    {"action": "issue", "product_code": product_code, "plan_code": plan},
                    admin_headers,
                )
                key = issued.get("key")
                if not key:
                    raise AssertionError("issue response did not include a key")
                normalized = "".join(key.upper().split()).replace("-", "")
                key_hash = hashlib.sha256(normalized.encode("ascii")).hexdigest()
                if issued.get("product_code") != product_code or issued.get("plan_code") != plan or issued.get("status") != "issued":
                    raise AssertionError("issue product/plan response mismatch")
                if not key.startswith(f"{key_prefix}{plan}-"):
                    raise AssertionError("generated key prefix does not match the selected product and plan")
                if issued.get("activated_at") is not None or issued.get("expires_at") is not None:
                    raise AssertionError("plan must start on first activation")

                cross_product = request_json(
                    base + "/license-check",
                    {"key_hash": key_hash, "plan_code": plan, "product_code": other_product},
                    public_headers,
                )
                if cross_product.get("valid") is not False:
                    raise AssertionError("license was accepted under the other product code")

                checked = request_json(
                    base + "/license-check",
                    {"key_hash": key_hash, "plan_code": plan, "product_code": product_code},
                    public_headers,
                )
                if (checked.get("valid") is not True or checked.get("status") != "active"
                        or checked.get("product_code") != product_code or checked.get("plan_code") != plan):
                    raise AssertionError("activation response mismatch")
                activated = parse_utc(checked.get("activated_at"))
                expires = parse_utc(checked.get("expires_at"))
                server_now = parse_utc(checked.get("server_now"))
                if expires != expected_expiry(activated, plan):
                    raise AssertionError("exact expiry does not match plan/calendar-month policy")
                if activated > server_now or expires <= server_now:
                    raise AssertionError("invalid active-window timestamps")

                revoked = request_json(
                    base + "/license-admin",
                    {"action": "revoke", "product_code": product_code, "key_hash": key_hash},
                    admin_headers,
                )
                if (revoked.get("ok") is not True or revoked.get("status") != "revoked"
                        or revoked.get("product_code") != product_code):
                    raise AssertionError("product-scoped revoke response mismatch")
                rejected = request_json(
                    base + "/license-check",
                    {"key_hash": key_hash, "plan_code": plan, "product_code": product_code},
                    public_headers,
                )
                if rejected.get("valid") is not False or rejected.get("status") != "revoked":
                    raise AssertionError("revoked key remained valid")
                print(f"SUPABASE_PRODUCT_PLAN_SMOKE_OK product_code={product_code} plan={plan} exactExpiry=verified revoke=verified")
            finally:
                # Clean up if assertion or a transient error occurs after issuance.
                if key_hash:
                    try:
                        request_json(
                            base + "/license-admin",
                            {"action": "revoke", "product_code": product_code, "key_hash": key_hash},
                            admin_headers,
                        )
                    except Exception:
                        pass
    print("SUPABASE_LICENSE_SMOKE_OK products=2 plans=5 keyAndHash=not-logged")


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        # Never print request payloads, keys, hashes, request headers, or response bodies.
        if isinstance(error, urllib.error.HTTPError):
            detail = f"HTTP {error.code} from {error.url.rsplit('/', 1)[-1]}"
        elif isinstance(error, urllib.error.URLError):
            detail = f"network error: {error.reason}"
        elif isinstance(error, (AssertionError, KeyError, ValueError)):
            detail = str(error)
        else:
            detail = type(error).__name__
        print(f"SUPABASE_LICENSE_SMOKE_FAILED {type(error).__name__}: {detail}", file=sys.stderr)
        raise SystemExit(1)
