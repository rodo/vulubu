#!/usr/bin/env python3
"""Check that every Android string key is translated in every locale.

The source language is English (`res/values/strings.xml`). Every
`res/values-<lang>/strings.xml` must define the **same** set of keys.

- Missing keys in a translation file → error (exit 1).
- Extra keys in a translation file (not in source) → error (exit 1).
- `translatable="false"` strings in the source are exempt.

Run manually:
    python3 tools/check_android_strings.py

The script is also wired into the pre-commit hook and the Android CI.
"""
from __future__ import annotations

import sys
import xml.etree.ElementTree as ET
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
MODULES = ("app", "admin")


def keys_in(path: Path) -> tuple[set[str], set[str]]:
    """Return (all_keys, non_translatable_keys) found in `path`."""
    tree = ET.parse(path)
    root = tree.getroot()
    all_keys: set[str] = set()
    non_translatable: set[str] = set()
    for el in root.findall("string"):
        name = el.get("name")
        if not name:
            continue
        all_keys.add(name)
        if el.get("translatable", "true").lower() == "false":
            non_translatable.add(name)
    return all_keys, non_translatable


def check_module(module: str) -> bool:
    """Return True on success, False if any locale is incomplete."""
    res_dir = REPO_ROOT / "android" / module / "src" / "main" / "res"
    source_file = res_dir / "values" / "strings.xml"

    if not source_file.exists():
        print(f"ℹ️  :{module}: no source strings file, skipping.")
        return True

    print(f"— :{module} —")
    source_keys, source_non_translatable = keys_in(source_file)
    expected = source_keys - source_non_translatable

    locale_dirs = sorted(
        d for d in res_dir.iterdir()
        if d.is_dir() and d.name.startswith("values-") and (d / "strings.xml").exists()
    )

    if not locale_dirs:
        print(f"ℹ️  :{module}: no translation locale found — nothing to check.")
        return True

    ok = True
    for d in locale_dirs:
        lang = d.name.removeprefix("values-")
        path = d / "strings.xml"
        translated, _ = keys_in(path)

        missing = expected - translated
        extra = translated - source_keys
        if missing or extra:
            ok = False
            print(f"❌  {lang} ({path.relative_to(REPO_ROOT)}):", file=sys.stderr)
            if missing:
                print("    missing keys:", file=sys.stderr)
                for key in sorted(missing):
                    print(f"      - {key}", file=sys.stderr)
            if extra:
                print("    unknown keys (not in source):", file=sys.stderr)
                for key in sorted(extra):
                    print(f"      - {key}", file=sys.stderr)
        else:
            print(f"✅  {lang}: {len(translated)}/{len(expected)} keys translated")
    return ok


def main() -> int:
    all_ok = all(check_module(m) for m in MODULES)
    if not all_ok:
        print(
            "\nAdd the missing translations to values-<lang>/strings.xml "
            "or remove the unknown keys.",
            file=sys.stderr,
        )
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
