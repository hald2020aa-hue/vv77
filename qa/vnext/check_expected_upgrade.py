#!/usr/bin/env python3
"""Fail closed unless a candidate matches the known APK's public update identity."""

import argparse
from pathlib import Path
import re
import subprocess
import sys

from check_upgrade_pair import Identity, blockers, read_apk


def expected_identity(package: str, minimum_code: int, fingerprint: str) -> Identity:
    fingerprint = fingerprint.lower()
    if not re.fullmatch(r"[0-9a-f]{64}", fingerprint) or minimum_code < 1:
        raise ValueError("Provide the public 64-digit SHA-256 signing fingerprint and the installed versionCode.")
    return Identity(package, minimum_code, frozenset({fingerprint}))


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("candidate", type=Path)
    parser.add_argument("--package", required=True)
    parser.add_argument("--minimum-code", type=int, required=True)
    parser.add_argument("--fingerprint", required=True)
    parser.add_argument("--aapt", required=True)
    parser.add_argument("--apksigner", required=True)
    args = parser.parse_args()
    try:
        expected = expected_identity(args.package, args.minimum_code, args.fingerprint)
        actual = read_apk(args.candidate, args.aapt, args.apksigner)
    except (OSError, subprocess.CalledProcessError, ValueError) as error:
        print(f"Update signature not verified: {error}", file=sys.stderr)
        return 2
    issues = blockers(expected, actual)
    if issues:
        print("Update blocked: " + " ".join(issues), file=sys.stderr)
        return 1
    print("Update signing, package and versionCode match. A backed-up device rehearsal remains required.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
