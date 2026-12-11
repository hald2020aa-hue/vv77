import unittest

from check_upgrade_pair import Identity, blockers, identity
from check_expected_upgrade import expected_identity


class UpgradePreflightTest(unittest.TestCase):
    def test_accepts_observed_signer_output_formats(self):
        meta = "package: name='eu.kanade.tachiyomi.enhanced.debugJ2K' versionCode='117'\n"
        digest = "3F" * 32
        for prefix in ["V2 Signer", "Signer #1", "V3 Signer #1"]:
            with self.subTest(prefix=prefix):
                actual = identity(meta, f"{prefix}: certificate SHA-256 digest: {digest}\n")
                self.assertEqual(117, actual.version)
                self.assertEqual(frozenset({digest.lower()}), actual.certs)

    def test_same_version_only_allowed_with_same_application_and_signer(self):
        current = Identity("example.app", 117, frozenset({"1" * 64}))
        self.assertEqual([], blockers(current, current))
        temporary_ci = Identity(current.package, current.version, frozenset({"2" * 64}))
        self.assertIn("fingerprints differ", blockers(current, temporary_ci)[0])

    def test_package_and_version_major_are_checked(self):
        meta = "package: name='org.example.app' versionCode='1' versionCodeMajor='2'"
        parsed = identity(meta, "Signer #1: certificate SHA-256 digest: " + "a" * 64)
        candidate = Identity("org.other.app", 33, parsed.certs)
        self.assertEqual((2 << 32) | 1, parsed.version)
        self.assertEqual(2, len(blockers(parsed, candidate)))

    def test_update_gate_rejects_different_temporary_ci_certificate(self):
        installed = expected_identity("eu.kanade.tachiyomi.enhanced.debugJ2K", 117, "F2" * 32)
        current = Identity(installed.package, 117, frozenset({"51" * 32}))
        self.assertEqual(frozenset({"f2" * 32}), installed.certs)
        self.assertNotEqual([], blockers(installed, current))
        self.assertEqual([], blockers(installed, installed))

    def test_update_gate_requires_a_full_public_certificate_digest(self):
        with self.assertRaises(ValueError):
            expected_identity("org.example.app", 117, "f2")
        with self.assertRaises(ValueError):
            expected_identity("org.example.app", 0, "ab" * 32)

    def test_missing_fingerprint_is_not_a_pass(self):
        with self.assertRaises(ValueError):
            identity("package: name='org.example.app' versionCode='1'", "verified")


if __name__ == "__main__":
    unittest.main()
