#!/usr/bin/env python3
"""Tiny UI driver for CI: find an on-screen element by text or content-description and tap it.
Usage: ui.py tap|long "<text or description>"   |   ui.py has "<text>"  (exit 0 if present)"""
import re, subprocess, sys, time

def dump():
    subprocess.run(["adb", "shell", "uiautomator", "dump", "/sdcard/ui.xml"], capture_output=True)
    return subprocess.run(["adb", "shell", "cat", "/sdcard/ui.xml"], capture_output=True, text=True).stdout

def find(label):
    xml = dump()
    for node in re.finditer(r"<node [^>]*>", xml):
        n = node.group(0)
        t = re.search(r' text="([^"]*)"', n)
        d = re.search(r'content-desc="([^"]*)"', n)
        text = t.group(1) if t else ""
        desc = d.group(1) if d else ""
        if label.lower() in (text.lower(), desc.lower()) or (len(label) > 6 and label.lower() in text.lower()):
            b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
            if not b:
                continue
            x1, y1, x2, y2 = map(int, b.groups())
            return (x1 + x2) // 2, (y1 + y2) // 2
    return None

cmd, label = sys.argv[1], sys.argv[2]
for _ in range(4):
    pos = find(label)
    if pos:
        if cmd == "tap":
            subprocess.run(["adb", "shell", "input", "tap", str(pos[0]), str(pos[1])])
        elif cmd == "swipe":  # swipe the element away to the right (e.g. a notification)
            subprocess.run(["adb", "shell", "input", "swipe", str(pos[0]), str(pos[1]), str(pos[0] + 900), str(pos[1]), "250"])
        elif cmd == "long":
            subprocess.run(["adb", "shell", "input", "swipe", str(pos[0]), str(pos[1]), str(pos[0]), str(pos[1]), "900"])
        sys.exit(0)
    time.sleep(1.5)
print(f"not found: {label}")
sys.exit(1)
