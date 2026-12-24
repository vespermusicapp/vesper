#!/usr/bin/env python3
"""Check Android string catalogs without Crowdin credentials or Android SDK."""
from __future__ import annotations

from collections import Counter
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET

ANDROID_NAME = "{http://schemas.android.com/apk/res/android}name"
# Java Formatter tokens used by Android resources. Exclude the optional space
# flag to avoid treating ordinary prose such as "100% complete" as a token.
FORMAT = re.compile(r"%(?:(\d+)\$)?([-#+0,(<]*)(?:\d+)?(?:\.\d+)?([tT][a-zA-Z]|[bBhHsScCdoxXeEfgGaA%n])")


def format_signature(value: str) -> Counter:
    """Normalize explicit and implicit argument indices; allow reordering."""
    result = Counter()
    implicit = 1
    previous = None
    for match in FORMAT.finditer(value):
        explicit, flags, conversion = match.groups()
        if conversion in ("%", "n"):
            result[(0, conversion)] += 1
            continue
        if "<" in flags:
            index = previous
        elif explicit:
            index = int(explicit)
        else:
            index = implicit
            implicit += 1
        previous = index
        result[(index, conversion)] += 1
    return result


def read_catalog(path: Path) -> dict[str, ET.Element]:
    root = ET.parse(path).getroot()
    if root.tag != "resources":
        raise ValueError(f"{path}: expected <resources>")
    entries = {}
    for entry in root:
        name = entry.get("name")
        if not name:
            raise ValueError(f"{path}: resource has no name ({entry.tag})")
        if name in entries:
            raise ValueError(f"{path}: duplicate resource {name}")
        entries[name] = entry
    return entries


def text_of(entry: ET.Element) -> str:
    return "".join(entry.itertext())


def format_errors(source: ET.Element, target: ET.Element, label: str) -> list[str]:
    if source.get("formatted") == "false":
        return []
    if format_signature(text_of(source)) != format_signature(text_of(target)):
        return [f"{label}: format placeholders differ from English"]
    return []


def validate_translation(source: dict[str, ET.Element], target: dict[str, ET.Element]) -> list[str]:
    errors = []
    for name, translated in target.items():
        original = source.get(name)
        if original is None:
            errors.append(f"{name}: resource does not exist in English")
            continue
        if original.get("translatable") == "false":
            errors.append(f"{name}: non-translatable resource")
            continue
        if original.tag != translated.tag:
            errors.append(f"{name}: resource type differs from English")
            continue
        if original.tag == "string":
            errors.extend(format_errors(original, translated, name))
        elif original.tag == "plurals":
            original_items = {item.get("quantity"): item for item in original}
            translated_items = {item.get("quantity"): item for item in translated}
            if len(translated_items) != len(translated) or "other" not in translated_items:
                errors.append(f"{name}: plural quantities must be unique and include other")
                continue
            for quantity, item in translated_items.items():
                reference = original_items.get(quantity)
                if reference is None:
                    reference = original_items.get("other")
                if reference is None:
                    errors.append(f"{name}/{quantity}: no English plural reference")
                else:
                    errors.extend(format_errors(reference, item, f"{name}/{quantity}"))
        elif original.tag == "string-array":
            if len(original) != len(translated):
                errors.append(f"{name}: array length differs from English")
            else:
                for index, (reference, item) in enumerate(zip(original, translated)):
                    errors.extend(format_errors(reference, item, f"{name}[{index}]"))
    return errors


def android_values_directory(tag: str) -> str:
    parts = tag.split("-")
    if len(parts) == 1:
        return f"values-{tag}"
    if len(parts) == 2 and (len(parts[1]) == 2 or parts[1].isdigit()):
        return f"values-{parts[0]}-r{parts[1]}"
    return "values-b+" + "+".join(parts)


def check_resources(res: Path) -> list[str]:
    source = read_catalog(res / "values" / "strings.xml")
    locales = ET.parse(res / "xml" / "locales_config.xml").getroot()
    languages = [locale.get(ANDROID_NAME) for locale in locales.findall("locale")]
    if not languages or None in languages or len(set(languages)) != len(languages) or "en" not in languages:
        return ["Invalid locale configuration: English and unique Android locale tags are required"]
    eligible = sum(entry.get("translatable") != "false" for entry in source.values())
    print(f"English: {eligible} translatable resources")
    errors = []
    for language in languages:
        if language == "en":
            continue
        path = res / android_values_directory(language) / "strings.xml"
        try:
            target = read_catalog(path)
        except (OSError, ET.ParseError, ValueError) as exc:
            errors.append(f"{language}: {exc}")
            continue
        print(f"{language}: {len(target)}/{eligible} resources present (missing strings use the default language)")
        errors.extend(f"{language}: {error}" for error in validate_translation(source, target))
    return errors


def main() -> int:
    res = Path(__file__).resolve().parents[1] / "app" / "src" / "main" / "res"
    try:
        errors = check_resources(res)
    except (OSError, ET.ParseError, ValueError) as exc:
        errors = [str(exc)]
    if errors:
        print("\n".join(errors), file=sys.stderr)
        return 1
    print("Android translation resources are valid.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
