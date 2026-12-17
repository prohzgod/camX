#!/usr/bin/env python3
"""Cài APK bản release lên máy ảo, chụp ảnh, chờ nhận diện dáng và gợi ý bố cục chạy, rồi lưu ảnh màn hình.

Test tự động chạy trên bản debug, nên bước này bắt các lỗi chỉ có ở bản đã rút gọn bằng R8.
Cách dùng: smoke_test.py app.apk screenshot.png
"""

import re
import statistics
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from collections.abc import Callable
from pathlib import Path
from typing import TypeVar

PACKAGE = "com.alfred.camx"
TIMEOUT_SECONDS = 90

T = TypeVar("T")


def adb(*args: str) -> bytes:
    return subprocess.run(["adb", *args], check=True, capture_output=True).stdout


def screen_nodes() -> list[ET.Element]:
    try:
        adb("shell", "rm", "-f", "/sdcard/ui.xml")
        adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
        return list(ET.fromstring(adb("exec-out", "cat", "/sdcard/ui.xml")).iter("node"))
    except (subprocess.CalledProcessError, ET.ParseError):
        return []


def find_enabled(label: str) -> tuple[int, int] | None:
    """Tâm của nút có nhãn [label], hoặc None nếu nút chưa hiện hoặc đang bị khóa."""
    for node in screen_nodes():
        if node.get("content-desc") == label and node.get("enabled") == "true":
            return center(node)
    return None


def find_bounds(label: str) -> tuple[int, int, int, int] | None:
    """Trái, trên, phải, dưới của phần có nhãn hoặc chữ [label]."""
    return next((bounds(node) for node in screen_nodes() if label in (node.get("content-desc"), node.get("text"))), None)


def find_analysis_rate() -> int | None:
    """Số khung hình phân tích mỗi giây, khi đã có khung hình được xử lý."""
    for node in screen_nodes():
        if match := re.match(r"(GPU|CPU) · (\d+) fps", node.get("text", "")):
            return int(match[2]) or None
    return None


def measure_analysis_rate() -> str:
    """Trung vị của nhiều lần đọc, vì máy ảo dao động mạnh và mấy giây đầu còn bận mở giao diện."""
    wait_for("nhịp phân tích", find_analysis_rate)
    time.sleep(10)
    rates = []
    for _ in range(9):
        time.sleep(2)
        rates.append(wait_for("nhịp phân tích", find_analysis_rate))
    return f"{statistics.median(rates)} fps ({min(rates)}–{max(rates)})"


def bounds(node: ET.Element) -> tuple[int, int, int, int]:
    left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds", "")))
    return left, top, right, bottom


def center(node: ET.Element) -> tuple[int, int]:
    left, top, right, bottom = bounds(node)
    return (left + right) // 2, (top + bottom) // 2


def find_text(text: str) -> tuple[int, int] | None:
    return next((center(node) for node in screen_nodes() if node.get("text") == text), None)


def scroll_to(text: str) -> tuple[int, int]:
    """Cuộn bảng đang mở cho tới khi thấy [text]."""

    def find() -> tuple[int, int] | None:
        if found := find_text(text):
            return found
        width, height = screen_size()
        adb("shell", "input", "swipe", *map(str, (width // 2, height * 3 // 4, width // 2, height // 3, 400)))
        return None

    return wait_for(f"“{text}”", find)


def screen_size() -> tuple[int, int]:
    """Cỡ màn hình đang dùng, kể cả khi vừa bị đổi bằng `wm size`."""
    width, height = re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size").decode())[-1]
    return int(width), int(height)


def tap(position: tuple[int, int]) -> None:
    adb("shell", "input", "tap", *map(str, position))


def wait_for(description: str, find: Callable[[], T | None]) -> T:
    deadline = time.monotonic() + TIMEOUT_SECONDS
    while time.monotonic() < deadline:
        if found := find():
            return found
        time.sleep(1)
    raise TimeoutError(f"Không thấy {description} sau {TIMEOUT_SECONDS} giây")


def wait_for_button(label: str) -> tuple[int, int]:
    return wait_for(f"nút “{label}”", lambda: find_enabled(label))


def check_tall_screen(directory: Path) -> None:
    """Trên màn hình cỡ điện thoại thật: nút zoom không che khung hình, và màn hình chỉnh ảnh mở được."""
    # 393 × 851 dp. Android không cho phóng quá 3 lần cỡ gốc 320 × 640 của máy ảo.
    adb("shell", "wm", "size", "786x1702")
    adb("shell", "wm", "density", "320")
    adb("shell", "am", "force-stop", PACKAGE)
    adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/.MainActivity")
    tap(wait_for_button("Chụp ảnh"))
    wait_for_button("Mở ảnh vừa chụp")
    frame = wait_for("khung hình", lambda: find_bounds("Khung hình. Chạm để lấy nét, giữ để khóa."))
    zoom = wait_for("nút zoom", lambda: find_bounds("Zoom 2"))
    shutter = wait_for("nút chụp", lambda: find_bounds("Chụp ảnh"))
    assert frame[3] <= zoom[1] < zoom[3] <= shutter[1], f"Nút zoom sai chỗ: {frame} {zoom} {shutter}"
    poses = wait_for("nút Dáng", lambda: find_bounds("Dáng"))
    assert frame[3] <= poses[1] and zoom[2] < poses[0], f"Nút Dáng sai chỗ: {frame} {zoom} {poses}"
    (directory / "camera.png").write_bytes(adb("exec-out", "screencap", "-p"))
    tap(wait_for("nút Kho dáng", lambda: find_text("Kho dáng")))
    wait_for("dáng yêu thích", lambda: find_bounds("Dáng 1"))
    (directory / "poses.png").write_bytes(adb("exec-out", "screencap", "-p"))
    adb("shell", "input", "keyevent", "KEYCODE_BACK")

    # Kho dáng trượt xuống hết thì các nút bên dưới mới nhận được cú chạm.
    tap(wait_for_button("Mở ảnh vừa chụp"))
    for name in ("Bộ lọc", "Chân dung", "Ánh sáng", "Chi tiết", "Cắt, xoay", "Ghép", "Đóng dấu"):
        tap(wait_for(f"thẻ {name}", lambda: find_text(name)))
        time.sleep(3)
        (directory / f"editor-{name}.png").write_bytes(adb("exec-out", "screencap", "-p"))


def check_modes(directory: Path) -> None:
    """Chế độ chân dung và quay video chạy được trên bản đã rút gọn, và nút chụp không bị bảng nào che."""
    for mode, start in (("Chuyên", "Chụp ảnh"), ("Sáng tạo", "Chụp ảnh"), ("Chân dung", "Chụp ảnh")):
        tap(wait_for(f"chế độ {mode}", lambda mode=mode: find_text(mode)))
        wait_for_button(start)
        time.sleep(3)
        (directory / f"mode-{mode}.png").write_bytes(adb("exec-out", "screencap", "-p"))
    tap(wait_for_button("Chụp ảnh"))
    wait_for_button("Chụp ảnh")

    tap(wait_for("chế độ Video", lambda: find_text("Video")))
    tap(wait_for_button("Bắt đầu quay"))
    stop = wait_for_button("Dừng quay")
    time.sleep(3)
    (directory / "mode-Video.png").write_bytes(adb("exec-out", "screencap", "-p"))
    tap(stop)
    wait_for_button("Bắt đầu quay")
    videos = adb("shell", "ls", "-l", "/sdcard/Movies/CamX").decode()
    assert re.search(r"\d{5,} .*\.mp4", videos), f"Không thấy video: {videos}"
    tap(wait_for("chế độ Ảnh", lambda: find_text("Ảnh")))
    wait_for_button("Chụp ảnh")


def main(apk: str, screenshot: Path) -> int:
    adb("install", "-r", apk)
    adb("shell", "pm", "grant", PACKAGE, "android.permission.CAMERA")
    adb("shell", "pm", "grant", PACKAGE, "android.permission.RECORD_AUDIO")
    adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/.MainActivity")
    try:
        tap(wait_for_button("Chụp ảnh"))
        wait_for_button("Mở ảnh vừa chụp")

        # Bảng số đo mặc định tắt, nên phải bật trong cài đặt nhanh.
        tap(wait_for_button("Cài đặt nhanh"))
        tap(scroll_to("Khung xương và số đo"))
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        print(f"::notice::Nhận diện dáng trên máy ảo: {measure_analysis_rate()}")

        # Trọng lực khi máy xoay 8 độ ngược chiều kim đồng hồ, tức là nghiêng trái.
        adb("emu", "sensor", "set", "acceleration", "1.365:9.715:0")
        wait_for("gợi ý máy nghiêng trái", lambda: find_text("Máy đang nghiêng trái. Chỉnh lại cho thẳng."))
        adb("emu", "sensor", "set", "acceleration", "0:9.81:0")
        check_tall_screen(screenshot.parent)
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        check_modes(screenshot.parent)
    except (TimeoutError, AssertionError) as error:
        print(f"::error::{error}")
        Path("logcat.txt").write_bytes(adb("logcat", "-d"))
        return 1
    finally:
        screenshot.write_bytes(adb("exec-out", "screencap", "-p"))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1], Path(sys.argv[2])))
