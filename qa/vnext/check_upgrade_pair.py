#!/usr/bin/env python3
"""Read-only APK update preflight; does not install, uninstall, or read device data."""

import argparse
from dataclasses import dataclass
from pathlib import Path
import re
import subprocess
import sys


@dataclass(frozen=True)
class Identity:
    package: str
    version: int
    certs: frozenset[str]


def identity(badging: str, signer_output: str) -> Identity:
    package_line = next((line for line in badging.splitlines() if line.startswith("package: ")), "")
    fields = dict(re.findall(r"([A-Za-z][A-Za-z0-9]*)='([^']*)'", package_line))
    name = fields.get("name", "")
    low = fields.get("versionCode", "")
    high = fields.get("versionCodeMajor", "0")
    if not re.fullmatch(r"[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z][A-Za-z0-9_]*)+", name):
        raise ValueError("APK package is missing or invalid")
    if not low.isascii() or not low.isdecimal() or not high.isascii() or not high.isdecimal():
        raise ValueError("APK versionCode is missing or invalid")
    if low.startswith("0") and len(low) != 1 or int(low) >= 2**32 or int(high) >= 2**31:
        raise ValueError("APK versionCode is outside supported bounds")
    certs = frozenset(
        match.lower() for match in re.findall(
            r"^\s*(?:(?:V\d+|APK)\s+)?Signer(?:\s+#\d+)?: certificate SHA-256 digest:\s*([0-9A-Fa-f]{64})\s*$",
            signer_output,
            re.MULTILINE | re.IGNORECASE,
        )
    )
    if not certs:
        raise ValueError("No verified signing certificate SHA-256 digest was reported")
    return Identity(name, (int(high) << 32) | int(low), certs)


def blockers(original: Identity, candidate: Identity) -> list[str]:
    failures = []
    if original.package != candidate.package:
        failures.append("Application IDs differ.")
    if original.certs != candidate.certs:
        failures.append("Signing certificate fingerprints differ; do not uninstall to force the update.")
    if candidate.version < original.version:
        failures.append("Candidate versionCode would downgrade the installed version.")
    return failures


def read_apk(path: Path, aapt: str, apksigner: str) -> Identity:
    if not path.is_file():
        raise ValueError(f"APK not found: {path}")
    # Absolute paths cannot be treated as tool options even when a filename starts with '-'.
    path = path.resolve()
    badging = subprocess.check_output([aapt, "dump", "badging", str(path)], text=True)
    signer = subprocess.check_output([apksigner, "verify", "--verbose", "--print-certs", str(path)], text=True)
    return identity(badging, signer)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("current_base_apk", type=Path, help="APK from the exact currently installed build")
    parser.add_argument("candidate_apk", type=Path)
    parser.add_argument("--aapt", default="aapt")
    parser.add_argument("--apksigner", default="apksigner")
    args = parser.parse_args()
    try:
        current = read_apk(args.current_base_apk, args.aapt, args.apksigner)
        candidate = read_apk(args.candidate_apk, args.aapt, args.apksigner)
    except (OSError, subprocess.CalledProcessError, ValueError) as exc:
        print(f"NOT VERIFIED: {exc}", file=sys.stderr)
        return 2
    for label, item in (("Current", current), ("Candidate", candidate)):
        print(f"{label}: {item.package}, versionCode={item.version}, certs={','.join(sorted(item.certs))}")
    issues = blockers(current, candidate)
    if issues:
        print("BLOCKED: " + " ".join(issues))
        return 1
    print("Metadata matches. Rehearse the upgrade with backed-up test data before use; data safety is not proven.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
