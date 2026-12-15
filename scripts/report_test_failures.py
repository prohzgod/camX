#!/usr/bin/env python3
"""In các test hỏng, kèm log camera của máy ảo, thành chú thích lỗi của GitHub, để đọc ngay trên trang commit.

Cách dùng: report_test_failures.py <thư mục gốc>
"""

import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

MAX_LENGTH = 3000
# Bỏ các dòng "at ..." để thấy nguyên nhân thay vì cả stack trace.
LOG_PATTERN = re.compile(r" [WEF] (CamX|CameraX|Camera\w*|CXCP|AndroidRuntime)\s*: (?!\s*at ).*")


def escape(text: str) -> str:
    return text.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")


def main(root: Path) -> None:
    reports = [p for p in root.glob("*/build/**/TEST-*.xml")]
    if not reports:
        print("::error::Không có kết quả test nào: lỗi xảy ra trước khi test chạy")
    for report in reports:
        for case in ET.parse(report).iter("testcase"):
            for failure in [*case.findall("failure"), *case.findall("error")]:
                name = f"{case.get('classname')}.{case.get('name')}"
                detail = (failure.text or failure.get("message") or "")[:MAX_LENGTH]
                print(f"::error title={escape(name)}::{escape(detail)}")

    logcat = root / "logcat.txt"
    if logcat.exists():
        lines = [line for line in logcat.read_text(errors="replace").splitlines() if LOG_PATTERN.search(line)]
        print(f"::error title=Log camera::{escape(chr(10).join(lines)[-MAX_LENGTH:])}")


if __name__ == "__main__":
    main(Path(sys.argv[1] if len(sys.argv) > 1 else "."))
