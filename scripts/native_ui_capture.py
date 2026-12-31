"""Capture actual emulator screens, at two sizes, without sign-in or personal data."""
from __future__ import annotations

import re
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path

SERIAL = "emulator-5554"
PACKAGE = "in.juet.studentportal"
OUTPUT = Path("native-ui-results")
APK = Path("app/build/outputs/apk/debug/app-debug.apk")
DUMP = "/sdcard/juet-qa-window.xml"


def adb(*args, timeout=30, check=True):
    return subprocess.run(["adb", "-s", SERIAL, *args], capture_output=True,
                          timeout=timeout, check=check).stdout


def nodes(tree):
    return [node for node in tree.iter("node") if node.get("text") or node.get("content-desc")]


def labels(tree):
    return [value for n in nodes(tree) for value in (n.get("text"), n.get("content-desc")) if value]


def dump():
    adb("shell", "uiautomator", "dump", "--compressed", DUMP, timeout=30)
    return ET.fromstring(adb("shell", "cat", DUMP))


def wait_label(label, timeout=50):
    deadline = time.monotonic() + timeout
    last = []
    while time.monotonic() < deadline:
        try:
            tree = dump()
            last = labels(tree)
            if any(label == value for value in last):
                return tree
        except (subprocess.SubprocessError, ET.ParseError):
            pass
        time.sleep(1)
    raise AssertionError(f"Expected native label {label!r}; visible labels: {last[:20]}")


def tap_tab(tree, name):
    candidates = []
    for node in nodes(tree):
        if name not in (node.get("text"), node.get("content-desc")):
            continue
        coords = [int(n) for n in re.findall(r"\d+", node.get("bounds", ""))]
        if len(coords) == 4 and coords[2] > coords[0] and coords[3] > coords[1]:
            candidates.append(coords)
    if not candidates:
        raise AssertionError(f"Missing native navigation control {name}")
    # The navigation bar is below the main content, which may have the same title.
    x1, y1, x2, y2 = max(candidates, key=lambda v: v[1])
    adb("shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2))


def capture(tree, name):
    (OUTPUT / f"{name}.xml").write_bytes(ET.tostring(tree, encoding="utf-8"))
    png = adb("exec-out", "screencap", "-p")
    if not png.startswith(b"\x89PNG\r\n\x1a\n"):
        raise AssertionError(f"No actual device screenshot for {name}")
    (OUTPUT / f"{name}.png").write_bytes(png)
    print(f"PASS native screen {name}: {', '.join(labels(tree)[:8])}", flush=True)


def launch():
    adb("shell", "am", "force-stop", PACKAGE)
    adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/.MainActivity", timeout=45)
    return wait_label("Student services")


def check_updates(tree, name):
    # Status must be a real network/snapshot/cache result, not fabricated feed data.
    deadline = time.monotonic() + 55
    statuses = []
    while time.monotonic() < deadline:
        statuses = labels(tree)
        if any("official sources checked" in x or "sources checked" in x or "snapshot" in x.lower()
               or "official site unavailable" in x.lower() for x in statuses):
            break
        try:
            tree = dump()
        except (subprocess.SubprocessError, ET.ParseError):
            pass
        time.sleep(1)
    else:
        raise AssertionError(f"{name}: live source check did not reach a result; last labels: {statuses[:15]}")
    print(f"{name} actual feed status: {statuses[:15]}", flush=True)
    return tree


def exercise(size):
    tree = launch()
    capture(tree, f"student-{size}")
    tap_tab(tree, "Updates")
    tree = wait_label("University updates")
    tree = check_updates(tree, f"updates-{size}")
    capture(tree, f"updates-{size}")
    full_live = any("All official sources checked" in value for value in labels(tree))
    tap_tab(tree, "Gmail")
    tree = wait_label("University Gmail")
    assert "Not connected" in labels(tree), "Disposable device must not be signed into Gmail"
    capture(tree, f"gmail-{size}")
    tap_tab(tree, "Job Alerts")
    tree = wait_label("Job post")
    capture(tree, f"jobs-{size}")
    tap_tab(tree, "Student")
    capture(wait_label("Student services"), f"return-{size}")
    return full_live


def main():
    # Refuse to run on a physical phone or another device.
    assert (adb("shell", "getprop", "ro.kernel.qemu").strip() == b"1" or
            adb("shell", "getprop", "ro.boot.qemu").strip() == b"1"), "Expected a disposable Android emulator"
    assert APK.is_file()
    OUTPUT.mkdir(exist_ok=True)
    adb("install", "-r", str(APK), timeout=120)
    try:
        default_live = exercise("default")
        adb("shell", "wm", "size", "720x1280")
        adb("shell", "wm", "density", "320")
        compact_live = exercise("compact")
        assert default_live or compact_live, "No full live university-source check succeeded on this emulator; do not mark API verification passed."
    finally:
        adb("shell", "wm", "size", "reset", check=False)
        adb("shell", "wm", "density", "reset", check=False)
        adb("shell", "rm", "-f", DUMP, check=False)
    print("PASS real user-visible navigation on standard and compact disposable emulator", flush=True)


if __name__ == "__main__":
    main()
