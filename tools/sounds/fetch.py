#!/usr/bin/env python3
"""Downloads the Freesound recordings listed in a sounds.toml or pack.toml into cache/.

Usage: fetch.py [TOML file]    (default: sounds.toml beside this script)

Needs a Freesound API key in the FREESOUND_API_KEY environment variable. For
every referenced sound it stores the metadata as cache/<id>.json and the
high-quality Ogg preview as cache/<id>.ogg, and rejects sounds whose license
is not CC0 1.0, CC BY 3.0 or CC BY 4.0.
"""

import json
import os
import sys
import tomllib
import urllib.parse
import urllib.request
from pathlib import Path

from common import CACHE, ROOT, sound_clips

API = "https://freesound.org/apiv2/sounds/{}/?"
FIELDS = "id,name,username,license,url,previews,duration,channels,samplerate"
TIMEOUT = 60
LICENSES = {
    "creativecommons.org/publicdomain/zero/1.0": "CC0-1.0",
    "creativecommons.org/licenses/by/3.0": "CC-BY-3.0",
    "creativecommons.org/licenses/by/4.0": "CC-BY-4.0",
}


def spdx(license_url):
    key = license_url.split("://", 1)[-1].rstrip("/")
    if key not in LICENSES:
        raise SystemExit(f"license not allowed: {license_url}")
    return LICENSES[key]


def freesound_ids(config):
    for sound in config.get("sound", []):
        for clip in sound_clips(sound):
            if "freesound" in clip:
                yield clip["freesound"]


def fetch(sound_id, key):
    meta_path = CACHE / f"{sound_id}.json"
    audio_path = CACHE / f"{sound_id}.ogg"
    if meta_path.exists() and audio_path.exists():
        return
    query = urllib.parse.urlencode({"fields": FIELDS, "token": key})
    with urllib.request.urlopen(API.format(sound_id) + query, timeout=TIMEOUT) as response:
        meta = json.load(response)
    meta["spdx"] = spdx(meta["license"])
    with urllib.request.urlopen(meta["previews"]["preview-hq-ogg"], timeout=TIMEOUT) as response:
        audio_path.write_bytes(response.read())
    meta_path.write_text(json.dumps(meta, indent=2))
    print(f"{sound_id}: {meta['name']} by {meta['username']} ({meta['spdx']})")


def main():
    if len(sys.argv) > 2:
        sys.exit(__doc__)
    source = Path(sys.argv[1]) if len(sys.argv) == 2 else ROOT / "sounds.toml"
    key = os.environ.get("FREESOUND_API_KEY")
    if not key:
        sys.exit("FREESOUND_API_KEY is not set")
    config = tomllib.loads(source.read_text())
    CACHE.mkdir(exist_ok=True)
    for sound_id in sorted(set(freesound_ids(config))):
        fetch(sound_id, key)


if __name__ == "__main__":
    main()
