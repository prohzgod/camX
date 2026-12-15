#!/usr/bin/env python3
"""Cài APK bản release lên máy ảo, chụp một tấm ảnh qua giao diện và lưu ảnh màn hình.

Test tự động chạy trên bản debug, nên bước này bắt các lỗi chỉ có ở bản đã rút gọn bằng R8.
Cách dùng: smoke_test.py app.apk screenshot.png
"""

import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

PACKAGE = "com.alfred.camx"
TIMEOUT_SECONDS = 90


def adb(*args: str) -> bytes:
    return subprocess.run(["adb", *args], check=True, capture_output=True).stdout


def find_enabled(label: str) -> tuple[int, int] | None:
    """Tâm của nút có nhãn [label], hoặc None nếu nút chưa hiện hoặc đang bị khóa."""
    try:
        adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
        tree = ET.fromstring(adb("exec-out", "cat", "/sdcard/ui.xml"))
    except (subprocess.CalledProcessError, ET.ParseError):
        return None
    for node in tree.iter("node"):
        if node.get("content-desc") == label and node.get("enabled") == "true":
            left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds", "")))
            return (left + right) // 2, (top + bottom) // 2
    return None


def wait_for(label: str) -> tuple[int, int]:
    deadline = time.monotonic() + TIMEOUT_SECONDS
    while time.monotonic() < deadline:
        if position := find_enabled(label):
            return position
        time.sleep(1)
    raise TimeoutError(f"Không thấy nút “{label}” sau {TIMEOUT_SECONDS} giây")


def main(apk: str, screenshot: Path) -> int:
    adb("install", "-r", apk)
    adb("shell", "pm", "grant", PACKAGE, "android.permission.CAMERA")
    adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/.MainActivity")
    try:
        x, y = wait_for("Take photo")
        adb("shell", "input", "tap", str(x), str(y))
        wait_for("Open last photo")
    except TimeoutError as error:
        print(f"::error::{error}")
        Path("logcat.txt").write_bytes(adb("logcat", "-d"))
        return 1
    finally:
        screenshot.write_bytes(adb("exec-out", "screencap", "-p"))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1], Path(sys.argv[2])))
