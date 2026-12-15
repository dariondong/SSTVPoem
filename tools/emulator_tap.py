#!/usr/bin/env python3
"""Find the centre of a UI Automator node whose text/content-desc contains a query.

Usage: emulator_tap.py <ui.xml> <query> [top|bottom|any]
Prints "x y" to stdout; exits 2 when not found. Debug info goes to stderr.
"""
import re
import sys
import xml.etree.ElementTree as ET


def main() -> int:
    if len(sys.argv) < 3:
        print("usage: emulator_tap.py <ui.xml> <query> [top|bottom|any]", file=sys.stderr)
        return 2
    xml_path, query = sys.argv[1], sys.argv[2]
    which = sys.argv[3] if len(sys.argv) > 3 else "any"
    try:
        root = ET.parse(xml_path).getroot()
    except Exception as exc:  # noqa: BLE001
        print(f"cannot parse {xml_path}: {exc}", file=sys.stderr)
        return 2
    matches = []
    for node in root.iter("node"):
        text = node.attrib.get("text", "")
        desc = node.attrib.get("content-desc", "")
        if query not in text and query not in desc:
            continue
        m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.attrib.get("bounds", ""))
        if not m:
            continue
        x1, y1, x2, y2 = map(int, m.groups())
        matches.append((text or desc, (x1 + x2) // 2, (y1 + y2) // 2, y1, y2))
    if not matches:
        print(f"not found: {query}", file=sys.stderr)
        return 2
    if which == "bottom":
        matches.sort(key=lambda item: item[3], reverse=True)
    elif which == "top":
        matches.sort(key=lambda item: item[3])
    label, x, y, y1, y2 = matches[0]
    print(f"[{which}] '{label}' bounds y={y1}..{y2} -> tap {x},{y}", file=sys.stderr)
    print(f"{x} {y}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
