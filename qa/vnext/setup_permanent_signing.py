#!/usr/bin/env python3
"""Generate VNEXT's permanent APK signer on the owner's computer and register it with GitHub."""
import argparse
import base64
import getpass
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys

REPO = "hald2020aa-hue/vv77"
BRANCH = "feature/ultimate-plus-vnext-smart-translation"
ALIAS = "manga-virus-vnext"
VARIABLE = "VNEXT_PERMANENT_SIGNER_SHA256"
KEYSTORE_SECRET = "VNEXT_PERMANENT_KEYSTORE_BASE64"
PASSWORD_SECRET = "VNEXT_PERMANENT_PASSWORD"


def command(*args: str, payload: bytes | None = None, private_env: dict | None = None) -> bytes:
    return subprocess.run(
        args, input=payload, env=private_env, check=True, stdout=subprocess.PIPE,
    ).stdout


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--complete", action="store_true", help="Finish a partial setup using the existing local keystore.")
    args = parser.parse_args()
    folder = Path.home() / ".manga-virus-vnext-signing"
    key = folder / "manga-virus-vnext.p12"
    try:
        role = json.loads(command("gh", "repo", "view", REPO, "--json", "viewerPermission"))["viewerPermission"]
        if role != "ADMIN":
            raise ValueError(f"Sign in via gh auth login using an account with admin access to {REPO}.")
        variables = {item["name"] for item in json.loads(command("gh", "variable", "list", "--repo", REPO, "--json", "name"))}
        registered = {item["name"] for item in json.loads(command("gh", "secret", "list", "--repo", REPO, "--json", "name"))}
        targets = {KEYSTORE_SECRET, PASSWORD_SECRET}
        if VARIABLE in variables:
            raise ValueError("The permanent fingerprint is already pinned. Setup will not replace it.")
        if (registered & targets or key.exists()) and not (args.complete and key.is_file()):
            raise ValueError("Signing material already exists. Do not generate a second key; use --complete only with the original local keystore from this setup.")
        if args.complete and not key.is_file():
            raise ValueError("Cannot complete setup without the original locally stored key.")
        password = getpass.getpass("Keystore password (not shown): ")
        if len(password) < 12 or "\r" in password or "\n" in password:
            raise ValueError("Use a strong password with at least 12 characters and no line breaks.")
        if not args.complete and password != getpass.getpass("Repeat keystore password: "):
            raise ValueError("Passwords do not match.")
        private_env = dict(os.environ, VNEXT_KEYTOOL_PASSWORD=password)
        os.umask(0o077)
        folder.mkdir(mode=0o700, exist_ok=True)
        if not key.exists():
            command(
                "keytool", "-genkeypair", "-alias", ALIAS, "-keyalg", "RSA", "-keysize", "3072",
                "-validity", "10950", "-dname", "CN=Manga Virus Ultimate Plus VNEXT",
                "-storetype", "PKCS12", "-keystore", str(key), "-storepass:env", "VNEXT_KEYTOOL_PASSWORD",
                private_env=private_env,
            )
        cert = command(
            "keytool", "-exportcert", "-alias", ALIAS, "-storetype", "PKCS12", "-keystore", str(key),
            "-storepass:env", "VNEXT_KEYTOOL_PASSWORD", private_env=private_env,
        )
        fingerprint = hashlib.sha256(cert).hexdigest()
        for name, payload in ((KEYSTORE_SECRET, base64.b64encode(key.read_bytes())),
                              (PASSWORD_SECRET, password.encode("utf-8"))):
            if name not in registered:
                command("gh", "secret", "set", name, "--repo", REPO, payload=payload)
        # Pin the public identity last, after both secrets have been stored.
        command("gh", "variable", "set", VARIABLE, "--repo", REPO, "--body", fingerprint)
    except (OSError, subprocess.CalledProcessError, ValueError, KeyError) as error:
        print(f"Setup stopped: {error}", file=sys.stderr)
        return 1

    print(f"Public SHA-256: {fingerprint}")
    print(f"Owner's keystore: {key}")
    print("Keep a second encrypted backup outside this repository and store the password separately.")
    print(f"Start verification: gh workflow run quality_gate.yml --repo {REPO} --ref {BRANCH}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
