import base64
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


ROOT = Path(__file__).resolve().parents[1]
GENERATOR = ROOT / "generate_api_config.py"


def synthetic_jwt(role: str) -> str:
    payload = json.dumps({"role": role}, separators=(",", ":")).encode("utf-8")
    encoded = base64.urlsafe_b64encode(payload).decode("ascii").rstrip("=")
    return "header." + encoded + ".signature"


class GenerateApiConfigTests(unittest.TestCase):
    def run_generator(self, url=None, key=None):
        with tempfile.TemporaryDirectory() as temp_dir:
            output = Path(temp_dir) / "LicenseApiConfig.java"
            env = os.environ.copy()
            env.pop("WAS_LICENSE_SUPABASE_URL", None)
            env.pop("WAS_LICENSE_SUPABASE_ANON_KEY", None)
            if url is not None:
                env["WAS_LICENSE_SUPABASE_URL"] = url
            if key is not None:
                env["WAS_LICENSE_SUPABASE_ANON_KEY"] = key
            result = subprocess.run(
                [sys.executable, str(GENERATOR), str(output)],
                env=env,
                text=True,
                capture_output=True,
                check=False,
            )
            generated = output.read_text(encoding="utf-8") if output.exists() else ""
            return result, generated

    def test_missing_public_config_keeps_offline_build_possible(self):
        result, generated = self.run_generator()
        self.assertEqual(result.returncode, 0)
        self.assertIn("ONLINE_CONFIG=not-configured", result.stdout)
        self.assertIn('SUPABASE_URL = ""', generated)
        self.assertIn('PUBLIC_API_KEY = ""', generated)

    def test_public_publishable_key_is_allowed(self):
        public_key = "sb_publishable_" + "A" * 32
        result, generated = self.run_generator("https://demo123.supabase.co", public_key)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("ONLINE_CONFIG=public-only", result.stdout)
        self.assertIn("https://demo123.supabase.co", generated)
        self.assertIn(public_key, generated)

    def test_legacy_anon_jwt_is_allowed(self):
        public_key = synthetic_jwt("anon")
        result, generated = self.run_generator("https://demo123.supabase.co/", public_key)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn(public_key, generated)

    def test_service_role_jwt_is_rejected(self):
        result, _ = self.run_generator("https://demo123.supabase.co", synthetic_jwt("service_role"))
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("Refusing to include a non-public", result.stderr)

    def test_supabase_secret_key_is_rejected(self):
        result, _ = self.run_generator("https://demo123.supabase.co", "sb_secret_" + "S" * 32)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("Refusing to include a Supabase secret", result.stderr)

    def test_non_supabase_or_http_endpoint_is_rejected(self):
        public_key = "sb_publishable_" + "A" * 32
        for url in ("http://demo123.supabase.co", "https://example.com", "https://demo123.supabase.co/path"):
            with self.subTest(url=url):
                result, _ = self.run_generator(url, public_key)
                self.assertNotEqual(result.returncode, 0)

    def test_partial_configuration_is_rejected(self):
        result, _ = self.run_generator("https://demo123.supabase.co", None)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("Set both public build variables", result.stderr)


if __name__ == "__main__":
    unittest.main(verbosity=2)
