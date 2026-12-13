#!/usr/bin/env python3
"""Compare the verified signing certificates and package metadata of two APKs.

The reference must be the exact APK currently installed on the user's device, or a
trusted copy of it. A matching certificate is necessary for an ordinary update, but
this check cannot prove installability, signing lineage, runtime behavior, or that
a certificate is owned by a particular person. No private key is read or modified.
"""
import argparse
import os
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path


class VerificationError(Exception):
    pass


def tool(name, explicit):
    if explicit:
        return explicit
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if sdk:
        relative = Path("platform-tools") if name == "adb" else Path("build-tools/36.0.0")
        candidate = Path(sdk) / relative / name
        if candidate.is_file():
            return str(candidate)
    found = shutil.which(name)
    if not found:
        component = "platform-tools" if name == "adb" else "build-tools 36.0.0"
        raise VerificationError(f"{name} not found; configure Android {component} or pass --{name}")
    return found


def run(args, failure=None):
    try:
        result = subprocess.run(args, capture_output=True, text=True, errors="replace", timeout=90,
                                env={**os.environ, "LC_ALL": "C"})
    except (OSError, subprocess.TimeoutExpired) as exc:
        raise VerificationError(f"Could not run {Path(args[0]).name}: {exc}") from exc
    if result.returncode != 0:
        raise VerificationError(failure or f"{Path(args[0]).name} could not verify {Path(args[-1]).name}")
    return result.stdout


def apk_identity(apk, apksigner, aapt):
    if not Path(apk).is_file():
        raise VerificationError(f"APK not found: {apk}")
    signatures = run([apksigner, "verify", "--verbose", "--print-certs", apk])
    count = re.search(r"^Number of signers:\s*(\d+)\s*$", signatures, re.MULTILINE)
    matches = re.findall(r"^Signer #(\d+) certificate SHA-256 digest:\s*([0-9a-fA-F:]+)\s*$", signatures, re.MULTILINE)
    parsed = {int(number): digest.replace(":", "").lower() for number, digest in matches}
    if not count or int(count.group(1)) < 1 or len(matches) != int(count.group(1)):
        raise VerificationError("Unable to determine every verified signer")
    if set(parsed) != set(range(1, int(count.group(1)) + 1)) or any(len(value) != 64 for value in parsed.values()):
        raise VerificationError("Invalid signer certificate digest")
    badging = run([aapt, "dump", "badging", apk])
    package = re.search(r"^package: name='([^']+)' versionCode='(\d+)'", badging, re.MULTILINE)
    if not package:
        raise VerificationError("Unable to read package name and version code")
    return package.group(1), int(package.group(2)), frozenset(parsed.values())


def compare_identity(candidate, reference, signer, aapt):
    candidate_identity = apk_identity(candidate, signer, aapt)
    reference_identity = apk_identity(reference, signer, aapt)
    verify_update(candidate_identity, reference_identity)
    return candidate_identity, reference_identity


def verify_update(candidate_identity, reference_identity):
    if candidate_identity[0] != reference_identity[0]:
        raise VerificationError("Package names differ")
    if candidate_identity[2] != reference_identity[2]:
        raise VerificationError("Signing certificates differ")
    if candidate_identity[1] < reference_identity[1]:
        raise VerificationError("Candidate version code is lower than the reference")


def read_installed_identity(package, adb, serial, signer, aapt):
    if not re.fullmatch(r"[a-zA-Z0-9_]+(?:\.[a-zA-Z0-9_]+)+", package):
        raise VerificationError("Invalid Android package name")
    command = [adb, "-s", serial] if serial else [adb]
    connection_error = "Connect and authorize one Android device over ADB"
    state = run([*command, "get-state"], connection_error).strip()
    if state != "device":
        raise VerificationError(connection_error)
    package_error = f"{package} is not installed for the current user or is not accessible"
    paths = run([*command, "shell", "pm", "path", "--user", "current", package], package_error)
    apk_paths = [line.removeprefix("package:") for line in paths.splitlines() if line.startswith("package:/")]
    if not apk_paths:
        raise VerificationError(package_error)
    if len(apk_paths) == 1:
        base = apk_paths[0]
    else:
        bases = [path for path in apk_paths if path.endswith("/base.apk")]
        if len(bases) != 1:
            raise VerificationError("Could not identify the installed base APK among the splits")
        base = bases[0]
    with tempfile.TemporaryDirectory(prefix="axmanager-installed-") as directory:
        installed = str(Path(directory) / "installed.apk")
        run([*command, "pull", base, installed], "ADB could not copy the installed base APK")
        return apk_identity(installed, signer, aapt)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("candidate", help="APK to check")
    parser.add_argument("reference", nargs="?", help="trusted APK matching the installed version")
    parser.add_argument("--device", action="store_true", help="read the installed base APK through ADB")
    parser.add_argument("--serial", help="ADB serial when using --device with multiple phones")
    parser.add_argument("--adb", help="path to Android adb")
    parser.add_argument("--apksigner", help="path to Android apksigner")
    parser.add_argument("--aapt", help="path to Android aapt")
    args = parser.parse_args()
    if args.device == bool(args.reference):
        parser.error("provide either a reference APK or --device")
    if not args.device and (args.serial or args.adb):
        parser.error("--serial and --adb require --device")
    try:
        signer = tool("apksigner", args.apksigner)
        aapt = tool("aapt", args.aapt)
        if args.device:
            candidate = apk_identity(args.candidate, signer, aapt)
            reference = read_installed_identity(candidate[0], tool("adb", args.adb), args.serial, signer, aapt)
            verify_update(candidate, reference)
        else:
            candidate, reference = compare_identity(args.candidate, args.reference, signer, aapt)
        print(f"Package {candidate[0]}: verified signer certificates match; version {candidate[1]} >= {reference[1]}.")
        print("Device installation, signing lineage, and application behavior are not verified.")
    except VerificationError as exc:
        print(f"Verification failed: {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
