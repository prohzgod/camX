"""Tạm thời: đo xen kẽ hai bản release trên cùng máy ảo."""
import sys
sys.path.insert(0, "scripts")
from smoke_test import *
def run(apk, new):
    subprocess.run(["adb", "uninstall", PACKAGE], capture_output=True)
    adb("install", "-r", apk); adb("shell", "pm", "grant", PACKAGE, "android.permission.CAMERA")
    adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/.MainActivity")
    wait_for_button("Take photo")
    if new:
        tap(wait_for_button("Quick settings"))
        tap(wait_for("công tắc", lambda: find_text("Skeleton and measurements")))
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
    rate = measure_analysis_rate()
    texts = [n.get("text") for n in screen_nodes() if n.get("text")]
    return rate + " | " + " / ".join(t for t in texts if "ms" in t or "fps" in t)
for i in range(3):
    print(f"::notice::SOSANH 0.3 lần {i+1}: {run(sys.argv[1], False)}")
    print(f"::notice::SOSANH 0.4 lần {i+1}: {run(sys.argv[2], True)}")
