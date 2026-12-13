#!/usr/bin/env python3
"""Sign an APK locally and save it only if it matches a trusted reference APK.

Run from a private terminal; passwords are requested interactively and are passed
to apksigner through its environment, never written into the repository. The
reference must be a trusted copy of the currently installed APK. The result must
still be tested on a device; this cannot verify signing lineage or behavior.
"""
import argparse
import getpass
import os
import subprocess
import sys
import tempfile
from pathlib import Path

from verify_apk_identity import VerificationError, compare_identity, tool


def sign_verified_apk(candidate, reference, keystore, alias, output, store_password, key_password,
                      apksigner, aapt):
    for path, label in ((candidate, "Candidate APK"), (reference, "Reference APK"), (keystore, "Keystore")):
        if not Path(path).is_file():
            raise VerificationError(f"{label} not found")
    target = Path(output)
    if not target.parent.is_dir():
        raise VerificationError("Output directory does not exist")
    if target.exists() or target.is_symlink():
        raise VerificationError("Output already exists")
    if not alias:
        raise VerificationError("Key alias is required")

    # Stay on the same filesystem so linking the verified file is atomic and
    # cannot overwrite an existing output, even if another process creates it.
    with tempfile.TemporaryDirectory(prefix=".axmanager-sign-", dir=target.parent) as temp:
        signed = Path(temp) / "signed.apk"
        env = {**os.environ, "AXMANAGER_SIGN_STORE_PASSWORD": store_password,
               "AXMANAGER_SIGN_KEY_PASSWORD": key_password}
        try:
            result = subprocess.run([
                apksigner, "sign", "--ks", str(keystore), "--ks-key-alias", alias,
                "--ks-pass", "env:AXMANAGER_SIGN_STORE_PASSWORD",
                "--key-pass", "env:AXMANAGER_SIGN_KEY_PASSWORD",
                "--out", str(signed), str(candidate),
            ], env=env, capture_output=True, timeout=120)
        except (OSError, subprocess.TimeoutExpired) as exc:
            raise VerificationError("Could not run apksigner") from exc
        finally:
            env.pop("AXMANAGER_SIGN_STORE_PASSWORD", None)
            env.pop("AXMANAGER_SIGN_KEY_PASSWORD", None)
        if result.returncode:
            raise VerificationError("Signing failed; check the keystore, alias and passwords")
        compare_identity(str(signed), str(reference), apksigner, aapt)
        try:
            os.link(signed, target)
        except OSError as exc:
            raise VerificationError("Could not create output without overwriting an existing file") from exc


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("candidate", help="APK to sign")
    parser.add_argument("reference", help="trusted APK matching the installed version")
    parser.add_argument("keystore", help="release keystore path")
    parser.add_argument("alias", help="release key alias")
    parser.add_argument("output", help="new output APK path; must not already exist")
    parser.add_argument("--apksigner", help="path to Android apksigner")
    parser.add_argument("--aapt", help="path to Android aapt")
    args = parser.parse_args()
    try:
        signer = tool("apksigner", args.apksigner)
        aapt = tool("aapt", args.aapt)
        store_password = getpass.getpass("Keystore password: ")
        key_password = getpass.getpass("Key password: ")
        sign_verified_apk(args.candidate, args.reference, args.keystore, args.alias, args.output,
                          store_password, key_password, signer, aapt)
        print("APK signed and verified against the reference. Device installation remains unverified.")
    except (VerificationError, EOFError, KeyboardInterrupt) as exc:
        print(f"Signing failed: {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
