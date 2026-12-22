import tempfile
import unittest
import zipfile
from pathlib import Path

from check_mobile_release import check, scan_apk


class ReleaseGuard(unittest.TestCase):
    def test_policy(self):
        self.assertTrue(check(b"https://161.35.93.33/v1/recap", True))
        self.assertFalse(check(b"OPENAI_API_KEY", True))
        self.assertFalse(check(b"api.openai.com", True))
        self.assertFalse(check(b"sk-" + b"a" * 40, False))

    def test_block_embedded_key_in_multidex_and_resources(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "fixture.apk"
            with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED) as apk:
                apk.writestr("AndroidManifest.xml", "test")
                apk.writestr("classes.dex", "safe")
                key = "sk-proj-" + "x" * 60
                apk.writestr("classes2.dex", key)
                apk.writestr("resources.arsc", key.encode("utf-16le"))
            self.assertEqual(scan_apk(path), ["classes2.dex", "resources.arsc"])
