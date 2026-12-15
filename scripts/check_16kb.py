#!/usr/bin/env python3
"""Kiểm tra thư viện native 64-bit trong APK đã căn theo trang nhớ 16 KB.

Google Play từ chối app nhắm tới Android 15 trở lên nếu thiếu điều này.
Cách dùng: check_16kb.py app.apk [app2.apk ...]
"""

import struct
import sys
import zipfile

PAGE = 16 * 1024
PT_LOAD = 1
ABIS_64 = ("lib/arm64-v8a/", "lib/x86_64/")


def load_alignments(elf: bytes) -> list[int]:
    if elf[:4] != b"\x7fELF" or elf[4] != 2 or elf[5] != 1:
        raise ValueError("không phải ELF 64-bit little-endian")
    (offset,) = struct.unpack_from("<Q", elf, 0x20)
    entry_size, count = struct.unpack_from("<HH", elf, 0x36)
    alignments = []
    for index in range(count):
        header = offset + index * entry_size
        if struct.unpack_from("<I", elf, header)[0] == PT_LOAD:
            alignments.append(struct.unpack_from("<Q", elf, header + 0x30)[0])
    return alignments


def data_offset(apk: zipfile.ZipFile, info: zipfile.ZipInfo) -> int:
    apk.fp.seek(info.header_offset + 26)
    name_length, extra_length = struct.unpack("<HH", apk.fp.read(4))
    return info.header_offset + 30 + name_length + extra_length


def check(path: str) -> tuple[int, list[str]]:
    problems = []
    with zipfile.ZipFile(path) as apk:
        libraries = [i for i in apk.infolist() if i.filename.startswith(ABIS_64) and i.filename.endswith(".so")]
        for info in libraries:
            alignments = load_alignments(apk.read(info))
            if not alignments or min(alignments) < PAGE:
                problems.append(f"{info.filename}: đoạn LOAD căn {alignments}, cần ít nhất {PAGE}")
            # Thư viện không nén được nạp thẳng từ APK nên vị trí trong file zip cũng phải căn.
            if info.compress_type == zipfile.ZIP_STORED and data_offset(apk, info) % PAGE:
                problems.append(f"{info.filename}: chưa căn 16 KB trong APK")
    return len(libraries), problems


def main(paths: list[str]) -> int:
    if not paths:
        print(__doc__)
        return 2
    failed = False
    for path in paths:
        count, problems = check(path)
        if count == 0:
            problems.append("không có thư viện native 64-bit nào, lõi Rust chưa được đóng gói")
        for problem in problems:
            # Cú pháp ::error:: để GitHub hiện lỗi ngay trên trang của commit.
            print(f"::error::{path}: {problem}")
        if not problems:
            print(f"{path}: {count} thư viện đạt chuẩn 16 KB")
        failed |= bool(problems)
    return int(failed)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
