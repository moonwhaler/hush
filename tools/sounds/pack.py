#!/usr/bin/env python3
"""Builds a sound pack from <pack dir>/pack.toml.

Usage: pack.py <pack dir> [output dir]

Renders every sound with the same cutting and loudness rules as the bundled
sounds, writes <id>-<version>.hushpack (a zip with manifest.json and the Opus
clips) to the output directory (default: <pack dir>/build) and prints the
pack's entry for the pack index, including its SHA-256.
"""

import hashlib
import json
import re
import sys
import tempfile
import tomllib
import zipfile
from pathlib import Path

from common import credit, render_sound, sound_clips, validate_sound

FORMAT = 1
GROUPS = {"NOISE", "WATER", "NATURE", "PLACES", "HOME"}
LANGUAGE_PATTERN = re.compile(r"[a-z]{2,3}")
ICONS = {
    "airplane",
    "alarm_clock",
    "cafe",
    "campfire",
    "cat",
    "city",
    "clock",
    "crickets",
    "fan",
    "forest",
    "frogs",
    "heart",
    "home",
    "ice",
    "laundry",
    "noise",
    "ocean",
    "pencil",
    "rain",
    "rain_heavy",
    "rain_light",
    "rain_window",
    "rumble",
    "shower",
    "stream",
    "surf",
    "thunder",
    "traffic",
    "train",
    "trees",
    "waterfall",
    "wind",
}
ID_PATTERN = re.compile(r"^[a-z][a-z0-9_]{0,39}$")
MAX_BYTES = 300 * 1024 * 1024
MAX_SOUNDS = 200
MAX_TEXT = 300


def validate(config):
    pack = config.get("pack", {})
    if not ID_PATTERN.match(pack.get("id", "")):
        sys.exit(f"invalid pack id: {pack.get('id')!r}")
    if not isinstance(pack.get("version"), int) or pack["version"] < 1:
        sys.exit("version must be a positive integer")
    for field in ("name", "description", "author"):
        validate_text(f"pack {field}", pack.get(field))
    if pack.get("homepage"):
        validate_link("pack homepage", pack["homepage"])
    validate_translations("pack", pack)
    keys = set()
    for sound in config.get("sound", []):
        key = sound.get("key", "")
        if not ID_PATTERN.match(key) or key in keys:
            sys.exit(f"invalid or duplicate key: {key!r}")
        keys.add(key)
        if sound.get("icon") is not None and sound["icon"] not in ICONS:
            sys.exit(f"{key}: icon must be one of {', '.join(sorted(ICONS))}")
        for field in ("name", "description"):
            validate_text(f"{key}: {field}", sound.get(field))
        validate_translations(key, sound)
        validate_sound(key, sound, GROUPS)
        for clip in sound_clips(sound):
            validate_credit(key, credit(clip))
    if not 0 < len(keys) <= MAX_SOUNDS:
        sys.exit(f"a pack needs 1 to {MAX_SOUNDS} sounds")


def validate_text(name, text):
    if not text or not text.strip() or len(text.strip()) > MAX_TEXT:
        sys.exit(f"{name} must have 1 to {MAX_TEXT} characters")


def validate_link(name, url):
    if not url.startswith("https://"):
        sys.exit(f"{name} must be an HTTPS link")


def validate_credit(key, credit):
    for field, text in credit._asdict().items():
        validate_text(f"{key}: credit {field}", text)
    validate_link(f"{key}: credit license_url", credit.license_url)
    validate_link(f"{key}: credit url", credit.url)


def validate_translations(name, table):
    """Exits when a translation of table has an invalid language code, name or description."""
    for language, texts in table.get("translations", {}).items():
        if not LANGUAGE_PATTERN.fullmatch(language):
            sys.exit(f"{name}: {language!r} is no ISO 639 language code")
        for field in ("name", "description"):
            validate_text(f"{name}: {language} {field}", texts.get(field))


def translations(table):
    """The name and description of every translation of table, by language code."""
    return {
        language: {"name": texts["name"], "description": texts["description"]}
        for language, texts in table.get("translations", {}).items()
    }


def manifest_sound(sound, bed, layers, credits):
    entry = {
        "key": sound["key"],
        "name": sound["name"],
        "description": sound["description"],
        "group": sound["group"],
        "credits": [{
            "title": c.title,
            "author": c.author,
            "license": c.license,
            "licenseUrl": c.license_url,
            "url": c.url,
        } for c in credits],
    }
    if sound.get("icon"):
        entry["icon"] = sound["icon"]
    if sound.get("translations"):
        entry["translations"] = translations(sound)
    if bed is not None:
        entry["bed"] = {"file": bed.file, "frames": bed.frames, "crossfadeFrames": bed.crossfade_frames}
    if layers:
        entry["layers"] = [{
            "minGap": params["min_gap"],
            "maxGap": params["max_gap"],
            "minGainDb": params["min_gain_db"],
            "maxGainDb": params["max_gain_db"],
            "maxPan": params["max_pan"],
            "maxOverlap": params["max_overlap"],
            "clips": [{"file": clip.file, "frames": clip.frames} for clip in clips],
        } for params, clips in layers]
    return entry


def main():
    if len(sys.argv) not in (2, 3):
        sys.exit(__doc__)
    base = Path(sys.argv[1]).resolve()
    out_dir = Path(sys.argv[2]).resolve() if len(sys.argv) == 3 else base / "build"
    config = tomllib.loads((base / "pack.toml").read_text())
    validate(config)
    pack = config["pack"]
    meta = {field: pack[field] for field in ("id", "version", "name", "description", "author")}
    if pack.get("translations"):
        meta["translations"] = translations(pack)
    with tempfile.TemporaryDirectory() as temp:
        folder = Path(temp)
        sounds = []
        licenses = []
        for sound in config["sound"]:
            bed, layers, credits = render_sound(sound, base, folder, f"{sound['key']}-")
            sounds.append(manifest_sound(sound, bed, layers, credits))
            licenses.extend(c.license for c in credits)
        manifest = {
            "format": FORMAT,
            **meta,
            "sounds": sounds,
        }
        if pack.get("homepage"):
            manifest["homepage"] = pack["homepage"]
        (folder / "manifest.json").write_text(json.dumps(manifest, indent=2, ensure_ascii=False))
        out_dir.mkdir(parents=True, exist_ok=True)
        target = out_dir / f"{pack['id']}-{pack['version']}.hushpack"
        with zipfile.ZipFile(target, "w") as archive:
            archive.write(folder / "manifest.json", "manifest.json", zipfile.ZIP_DEFLATED)
            for clip in sorted(folder.glob("*.opus")):
                archive.write(clip, clip.name, zipfile.ZIP_STORED)
    size = target.stat().st_size
    if size > MAX_BYTES:
        target.unlink()
        sys.exit(f"the pack takes {size} bytes, more than 300 MiB")
    with target.open("rb") as f:
        sha256 = hashlib.file_digest(f, "sha256").hexdigest()
    entry = {
        **meta,
        "url": f"<download URL of {target.name}>",
        "sha256": sha256,
        "size": size,
        "sounds": len(sounds),
        "licenses": list(dict.fromkeys(licenses)),
        "minFormat": FORMAT,
    }
    print(f"{target} ({size} bytes)")
    print(json.dumps(entry, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    main()
