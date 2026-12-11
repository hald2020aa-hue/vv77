import base64
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest
from unittest.mock import patch

import setup_permanent_signing as setup


@unittest.skipUnless(shutil.which("keytool"), "JDK keytool required")
class PermanentSetupTest(unittest.TestCase):
    def test_generates_an_owner_copy_then_pins_after_uploads(self):
        real_command = setup.command
        writes = []
        password = "unit-test-only-credential"

        def command(*args, **kwargs):
            if args[0] == "keytool":
                return real_command(*args, **kwargs)
            if args[1:3] == ("repo", "view"):
                return b'{"viewerPermission":"ADMIN"}'
            if args[2] == "list":
                return b'[]'
            writes.append((args, kwargs))
            return b""

        with tempfile.TemporaryDirectory() as home, patch.dict(os.environ, {"HOME": home}), patch.object(
            setup, "command", side_effect=command
        ), patch.object(setup.getpass, "getpass", return_value=password), patch("sys.argv", ["setup"]), patch("builtins.print"):
            self.assertEqual(0, setup.main())
            path = Path(home) / ".manga-virus-vnext-signing" / "manga-virus-vnext.p12"
            self.assertTrue(path.is_file())
            self.assertEqual(0, path.stat().st_mode & 0o077)
            self.assertEqual([setup.KEYSTORE_SECRET, setup.PASSWORD_SECRET, setup.VARIABLE], [a[3] for a, _ in writes])
            self.assertEqual(path.read_bytes(), base64.b64decode(writes[0][1]["payload"]))
            self.assertEqual(password.encode(), writes[1][1]["payload"])
            cert = subprocess.check_output([
                "keytool", "-exportcert", "-storetype", "PKCS12", "-alias", setup.ALIAS,
                "-keystore", str(path), "-storepass:env", "VNEXT_TEST_PASSWORD",
            ], env=dict(os.environ, VNEXT_TEST_PASSWORD=password))
            self.assertEqual(hashlib.sha256(cert).hexdigest(), writes[2][0][-1])

    def test_does_not_replace_a_pinned_signer(self):
        responses = [b'{"viewerPermission":"ADMIN"}', json.dumps([{"name": setup.VARIABLE}]).encode(), b"[]"]
        with patch.object(setup, "command", side_effect=responses) as command, patch(
            "sys.argv", ["setup"]
        ), patch("builtins.print"), patch.object(setup.getpass, "getpass") as prompt:
            self.assertEqual(1, setup.main())
            self.assertEqual(3, command.call_count)
            prompt.assert_not_called()
