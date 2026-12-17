#!/usr/bin/env python3
"""In lỗi build, các test hỏng và log camera của máy ảo thành chú thích lỗi của GitHub, để đọc ngay trên trang commit.

Cách dùng: report_test_failures.py <thư mục gốc>
"""

import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

MAX_LENGTH = 3000
# Bỏ các dòng "at ..." để thấy nguyên nhân thay vì cả stack trace.
LOG_PATTERN = re.compile(r" [WEF] (CamX\w*|CameraX|Camera\w*|CXCP|AndroidRuntime)\s*: (?!\s*at ).*")

# Vì sao tiến trình chết: lỗi native kèm ngăn xếp, lỗi Java kèm ngăn xếp, hoặc bị hệ thống tắt do thiếu bộ nhớ.
CRASH_PATTERN = re.compile(
    r" F DEBUG\s*: .*(signal|Abort message|>>>|#\d\d pc)| F libc\s*: | E AndroidRuntime\s*: "
    r"|lowmemorykiller|ActivityManager: (Killing|Process) .*camx"
)


def escape(text: str) -> str:
    return text.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")


def build_errors(log: str) -> str:
    """Phần nguyên nhân trong log của Gradle: lỗi biên dịch và mục "What went wrong"."""
    compiler = [line for line in log.splitlines() if re.match(r"(e: |ERROR|error: |Missing class)", line)]
    causes = re.findall(r"\* What went wrong:\n(.*?)\n\* Try:", log, re.DOTALL)
    return "\n".join(compiler + causes)


def main(root: Path) -> None:
    build_log = root / "build.log"
    if build_log.exists() and (errors := build_errors(build_log.read_text(errors="replace"))):
        print(f"::error title=Lỗi build::{escape(errors[:MAX_LENGTH])}")
        return
    reports = [p for p in root.glob("*/build/**/TEST-*.xml")]
    if not reports:
        print("::error::Không có kết quả test nào: lỗi xảy ra trước khi test chạy")
    for report in reports:
        for case in ET.parse(report).iter("testcase"):
            for failure in [*case.findall("failure"), *case.findall("error")]:
                name = f"{case.get('classname')}.{case.get('name')}"
                detail = (failure.text or failure.get("message") or "")[:MAX_LENGTH]
                print(f"::error title={escape(name)}::{escape(detail)}")
                # Chú thích bị cắt ngắn, còn nhật ký thì giữ trọn để thấy nguyên nhân gốc.
                print(f"{name}\n{failure.text or ''}")

    logcat = root / "logcat.txt"
    if logcat.exists():
        log = logcat.read_text(errors="replace").splitlines()
        if crash := [line[33:] for line in log if CRASH_PATTERN.search(line)]:
            print(f"::error title=Tiến trình chết::{escape(chr(10).join(crash)[:MAX_LENGTH])}")
        lines = [line for line in log if LOG_PATTERN.search(line)]
        print(f"::error title=Log camera::{escape(chr(10).join(lines)[-MAX_LENGTH:])}")


if __name__ == "__main__":
    main(Path(sys.argv[1] if len(sys.argv) > 1 else "."))
