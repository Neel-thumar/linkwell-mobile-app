#!/usr/bin/env python3
"""Tiny adb UI driver for testing the app on a phone: read the screen, tap by text.

  tools/adb_ui.py dump            # all texts on screen (uiautomator)
  tools/adb_ui.py tap "Status"    # tap the first node whose text or content-desc contains this
  tools/adb_ui.py exact "Turn on"  # tap the node with exactly this text
  tools/adb_ui.py xy 583 1516     # tap coordinates
As a module: `import adb_ui; adb_ui.tap("Send"); adb_ui.texts()`. Needs `adb` on PATH and one device.
Note: the first node containing the text wins ("Delete" also matches a dialog title): match exactly with `dump()` nodes when needed.
"""
import re, subprocess, sys, time, xml.etree.ElementTree as ET


def sh(*a):
    return subprocess.run(["adb", *a], capture_output=True, text=True).stdout


def dump():
    sh("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    x = sh("shell", "cat", "/sdcard/ui.xml")
    return list(ET.fromstring(x[x.index("<"):]).iter("node"))


def center(n):
    a = list(map(int, re.findall(r"\d+", n.get("bounds"))))
    return (a[0] + a[2]) // 2, (a[1] + a[3]) // 2


def texts(nodes=None):
    return [t for n in (nodes or dump()) if (t := n.get("text") or n.get("content-desc"))]


def find(sub, nodes=None):
    for n in (nodes or dump()):
        if sub.lower() in ((n.get("text") or "") + " " + (n.get("content-desc") or "")).lower():
            return n


def tap_xy(x, y):
    sh("shell", "input", "tap", str(x), str(y))


def tap(sub, wait=1.2):
    n = find(sub)
    if n is None:
        raise SystemExit("not found: " + sub + " in " + str(texts()[:30]))
    tap_xy(*center(n))
    time.sleep(wait)


def tap_exact(label, wait=1.2):
    """Only a node whose whole text or content-desc is this; the last one, which is a dialog's button rather than its title."""
    n = [n for n in dump() if label in (n.get("text"), n.get("content-desc"))]
    if not n:
        raise SystemExit("not found: " + label + " in " + str(texts()[:30]))
    tap_xy(*center(n[-1]))
    time.sleep(wait)


if __name__ == "__main__":
    if sys.argv[1] == "dump":
        print("\n".join(texts()))
    elif sys.argv[1] == "tap":
        tap(sys.argv[2])
    elif sys.argv[1] == "exact":
        tap_exact(sys.argv[2])
    elif sys.argv[1] == "xy":
        tap_xy(sys.argv[2], sys.argv[3])
