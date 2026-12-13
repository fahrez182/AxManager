#!/usr/bin/env python3
"""Check the native entries under lib/arm64-v8a in an AxManager APK."""

import argparse
import re
import struct
import zipfile


ARM64_DIR = "lib/arm64-v8a/"
EXCLUDED = {
    "libXYImageRestore.so", "libart_helper.so", "libhwui_ext.so", "libzn_loader.so",
    "libcodmmenu.so",
}
REQUIRED = {
    "libcodm_assist.so", "libax_offline.so",
    "libAres.so", "libAres4.so", "libV3XXLIGH.so",
}
# The installer extracts these ART inputs alongside the native binaries.
DEX_ENTRIES = {"libaxreignite.so", "libaxshboot.so"}
ELF_HEADER = struct.Struct("<16sHHIQQQIHHHHHH")
PROGRAM_HEADER = struct.Struct("<IIQQQQQQ")


def check_elf(stream, size, *, allow_executable=False):
    header = stream.read(ELF_HEADER.size)
    if len(header) != ELF_HEADER.size or header[:7] != b"\x7fELF\x02\x01\x01":
        raise ValueError("expected a 64-bit little-endian ELF header")
    (_, kind, machine, version, _, ph_offset, _, _, header_size,
     ph_size, ph_count, _, _, _) = ELF_HEADER.unpack(header)
    if machine != 183 or version != 1:
        raise ValueError("expected AArch64 ELF version 1")
    if kind != 3 and not (allow_executable and kind == 2):
        raise ValueError("expected a shared ELF object")
    if (header_size != ELF_HEADER.size or ph_size != PROGRAM_HEADER.size
            or ph_offset < header_size or not 0 < ph_count < 0xffff
            or ph_offset + ph_count * ph_size > size):
        raise ValueError("invalid ELF program header table")

    stream.seek(ph_offset)
    has_load = False
    for _ in range(ph_count):
        ph_type, _, offset, _, _, file_size, mem_size, _ = PROGRAM_HEADER.unpack(
            stream.read(ph_size)
        )
        if ph_type == 1:  # PT_LOAD
            if file_size > mem_size or (file_size and offset + file_size > size):
                raise ValueError("invalid ELF load segment")
            has_load |= file_size > 0
    if not has_load:
        raise ValueError("ELF has no file-backed load segment")


def verify(path):
    with zipfile.ZipFile(path) as apk:
        entries = {}
        for entry in apk.infolist():
            if not entry.filename.startswith(ARM64_DIR) or not entry.filename.endswith(".so"):
                continue
            name = entry.filename.removeprefix(ARM64_DIR)
            if "/" in name or name in entries:
                raise ValueError(f"{entry.filename}: unexpected path or duplicate entry")
            if name in EXCLUDED:
                raise ValueError(f"{entry.filename}: library excluded from packaging")
            entries[name] = entry

        missing = REQUIRED - entries.keys()
        if missing:
            raise ValueError(f"missing ARM64 libraries: {', '.join(sorted(missing))}")
        for name, entry in entries.items():
            with apk.open(entry) as stream:
                try:
                    if name in DEX_ENTRIES:
                        if entry.file_size < 112 or not re.fullmatch(rb"dex\n[0-9]{3}\x00", stream.read(8)):
                            raise ValueError("expected an Android DEX file")
                    else:
                        check_elf(stream, entry.file_size, allow_executable=name == "libbusybox.so")
                except (ValueError, struct.error) as exc:
                    raise ValueError(f"{entry.filename}: {exc}") from exc
    return len(entries)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk")
    args = parser.parse_args()
    try:
        count = verify(args.apk)
    except (OSError, ValueError, zipfile.BadZipFile) as exc:
        parser.exit(1, f"APK native check failed: {exc}\n")
    print(f"Checked {count} ARM64 entries in the APK")


if __name__ == "__main__":
    main()
