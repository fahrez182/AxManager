#!/usr/bin/env python3
"""Run the COD Mobile game-mode plugin over an explicitly authorized ADB connection."""

import argparse
import pathlib
import subprocess
import sys
import uuid


PACKAGES = {
    "global": "com.activision.callofduty.shooter",
    "garena": "com.garena.game.codm",
    "korea": "com.tencent.tmgp.kr.codm",
    "vietnam": "com.vng.codmvn",
}
REMOTE_DIR = "/data/local/tmp/axmanager-codm-adb"
REMOTE_BIN = REMOTE_DIR + "/system/bin/codm-mode"


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default="adb", help="Path to Android platform-tools adb")
    parser.add_argument("--serial", help="ADB device serial, when more than one device is connected")
    parser.add_argument("--region", choices=PACKAGES, default="global")
    parser.add_argument("action", choices=("status", "config", "display", "enable", "restore", "launch"))
    args = parser.parse_args(argv)

    # A release ZIP places the original plugin script alongside this utility.
    source = pathlib.Path(__file__).resolve().with_name("codm-mode")
    if not source.is_file():
        source = pathlib.Path(__file__).resolve().parent.parent / "plugins/codm_performance/system/bin/codm-mode"
    if not source.is_file():
        print("COD Mobile plugin script not found.", file=sys.stderr)
        return 1

    adb = [args.adb] + (["-s", args.serial] if args.serial else [])
    temporary = REMOTE_BIN + "." + uuid.uuid4().hex
    steps = [
        ["shell", "mkdir", "-p", REMOTE_DIR + "/system/bin"],
        ["push", str(source), temporary],
        ["shell", "mv", temporary, REMOTE_BIN],
    ]
    operation = ["shell", "sh", REMOTE_BIN, args.action]
    if args.action != "display":
        operation.append(PACKAGES[args.region])
    steps.append(operation)
    try:
        for step in steps:
            result = subprocess.run(adb + step, check=False)
            if result.returncode:
                print("ADB operation failed; check the output above. Saved state, if any, is retained.", file=sys.stderr)
                return result.returncode if result.returncode > 0 else 1
    except OSError as error:
        print(f"Could not run ADB: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
