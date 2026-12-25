#!/usr/bin/env python3
"""Check Android strings, plural forms and numbered arguments in both languages."""
from collections import Counter
from pathlib import Path
import re
import sys
from xml.etree import ElementTree

RES = Path(__file__).resolve().parents[1] / "app/src/main/res"
FORMAT = re.compile(r"%(?:(\d+)\$)?[-+0, #(<]*\d*(?:\.\d+)?([a-zA-Z%])")


def arguments(text):
    result = Counter()
    unnumbered = 0
    for number, kind in FORMAT.findall(text.replace("%%", "")):
        if kind in ("n", "%"):
            continue
        if not number:
            unnumbered += 1
            number = str(unnumbered)
        result[number, kind.lower()] += 1
    return result


def read(folder):
    result = {}
    for path in sorted((RES / folder).glob("*.xml")):
        for entry in ElementTree.parse(path).getroot():
            if entry.tag not in ("string", "plurals") or entry.get("translatable") == "false":
                continue
            name = entry.attrib["name"]
            if name in result:
                raise ValueError(f"{path.name} duplicates {name}")
            if entry.tag == "plurals":
                if entry.find("item[@quantity='other']") is None:
                    raise ValueError(f"{folder}/{name} needs an 'other' form")
                items = list(entry)
            else:
                items = [entry]
            for item in items:
                text = "".join(item.itertext()).strip()
                if not text:
                    raise ValueError(f"{folder}/{name} is empty")
                signature = (entry.tag, arguments(text))
                if result.setdefault(name, signature) != signature:
                    raise ValueError(f"{folder}/{name} has inconsistent plural arguments")
    return result


def main():
    english, chinese = read("values"), read("values-zh")
    if not english:
        sys.exit("No translatable resources found")
    mismatched = [key for key in sorted(english.keys() | chinese.keys())
                  if english.get(key) != chinese.get(key)]
    if mismatched:
        sys.exit("Missing resources or mismatched arguments: " + ", ".join(mismatched))
    print(f"Checked {len(english)} English and Simplified Chinese resources.")


if __name__ == "__main__":
    main()
