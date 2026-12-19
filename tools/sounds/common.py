"""Rendering shared by process.py (bundled sounds) and pack.py (sound packs).

A clip comes from one of three sources: `freesound = <id>` (fetched into cache/
by fetch.py, credited from its metadata), `file = "<path>"` or
`lavfi = "<ffmpeg lavfi source>"`; the last two need a `[credit]` table with
title, author, license, license_url and url.
"""

import json
import re
import subprocess
import sys
from pathlib import Path
from typing import NamedTuple

ROOT = Path(__file__).resolve().parent
CACHE = ROOT / "cache"
RATE = 48_000
BED_LOUDNESS = -23.0
CLIP_LOUDNESS = -20.0
PEAK_LIMIT = 0.89
MIN_CLIP_SECONDS = 0.1
MAX_CLIP_SECONDS = 600
MAX_OVERLAP = 32
CREDIT_FIELDS = ("title", "author", "license", "license_url", "url")


class Bed(NamedTuple):
    file: str
    frames: int
    crossfade_frames: int


class Clip(NamedTuple):
    file: str
    frames: int


class Credit(NamedTuple):
    title: str
    author: str
    license: str
    license_url: str
    url: str


def ffmpeg(*args):
    result = subprocess.run(["ffmpeg", "-hide_banner", "-nostdin", "-y", *args], capture_output=True, text=True)
    if result.returncode != 0:
        sys.exit(result.stderr)
    return result.stderr


def loudness(path):
    """Integrated loudness in LUFS (ITU-R BS.1770 with gating)."""
    log = ffmpeg("-i", str(path), "-af", "ebur128=framelog=quiet", "-f", "null", "-")
    values = re.findall(r"I:\s+(-?[\d.]+) LUFS", log)
    if not values or float(values[-1]) <= -70:
        sys.exit(f"{path.name}: silent")
    return float(values[-1])


def source_input(clip, base):
    """The ffmpeg input arguments of a clip's source; base resolves relative file paths."""
    if "freesound" in clip:
        return ["-i", str(CACHE / f"{clip['freesound']}.ogg")]
    if "file" in clip:
        return ["-i", str(base / clip["file"])]
    return ["-f", "lavfi", "-i", clip["lavfi"]]


def credit(clip):
    """The credit of a clip's source."""
    if "freesound" in clip:
        meta = json.loads((CACHE / f"{clip['freesound']}.json").read_text())
        links = (meta[field].replace("http://", "https://", 1) for field in ("license", "url"))
        return Credit(meta["name"], meta["username"], meta["spdx"], *links)
    return Credit(*(clip["credit"][field] for field in CREDIT_FIELDS))


def render(clip, base, frames, channels, target, fades, out):
    """Cuts frames at RATE from the clip's source, sets its loudness to target plus the clip's gain_db
    and encodes Opus to out."""
    raw = out.with_suffix(".wav")
    cut = f"aresample={RATE},atrim=start_sample={round(clip.get('start', 0.0) * RATE)},asetpts=PTS-STARTPTS,"
    cut += f"atrim=end_sample={frames},apad=whole_len={frames}{fades}"
    ffmpeg(*source_input(clip, base), "-af", cut, "-ac", str(channels), "-c:a", "pcm_s16le", str(raw))
    gain = target + clip.get("gain_db", 0.0) - loudness(raw)
    level = f"volume={gain:.2f}dB,alimiter=limit={PEAK_LIMIT}:level=false:latency=true"
    bitrate = "80k" if channels == 2 else "48k"
    ffmpeg("-i", str(raw), "-af", level, "-c:a", "libopus", "-b:a", bitrate, "-application", "audio", str(out))
    raw.unlink()


def sound_clips(sound):
    """The bed and the layer clips of a sound."""
    if "bed" in sound:
        yield sound["bed"]
    for layer in sound.get("layer", []):
        yield from layer.get("clip", [])


def validate_sound(name, sound, groups):
    """Exits when a sound's group, bed, layers or clip sources are invalid."""
    if sound.get("group") not in groups:
        sys.exit(f"{name}: invalid group")
    if "bed" not in sound and not sound.get("layer"):
        sys.exit(f"{name}: needs a bed or a layer")
    if "bed" in sound:
        bed = sound["bed"]
        if not 0 < bed["crossfade"] <= bed["length"]:
            sys.exit(f"{name}: crossfade must be positive and at most the loop length")
        if bed["length"] + bed["crossfade"] > MAX_CLIP_SECONDS:
            sys.exit(f"{name}: the bed and its crossfade may last at most {MAX_CLIP_SECONDS} s")
    for layer in sound.get("layer", []):
        if not 0 <= layer["min_gap"] <= layer["max_gap"] or layer["max_gap"] <= 0:
            sys.exit(f"{name}: invalid gap range")
        if layer.get("min_gain_db", 0.0) > layer.get("max_gain_db", 0.0) or not 1 <= layer.get("max_overlap", 2) <= MAX_OVERLAP:
            sys.exit(f"{name}: invalid layer level or overlap")
        if not 0 <= layer.get("max_pan", 0.5) <= 1:
            sys.exit(f"{name}: max_pan must be within 0 and 1")
        if not layer.get("clip") or any(not MIN_CLIP_SECONDS <= clip["length"] <= MAX_CLIP_SECONDS for clip in layer["clip"]):
            sys.exit(f"{name}: layers need clips of {MIN_CLIP_SECONDS} to {MAX_CLIP_SECONDS} s")
    for clip in sound_clips(sound):
        sources = [key for key in ("freesound", "file", "lavfi") if key in clip]
        if len(sources) != 1:
            sys.exit(f"{name}: every clip needs exactly one of freesound, file or lavfi")
        if sources[0] != "freesound" and any(not clip.get("credit", {}).get(f) for f in CREDIT_FIELDS):
            sys.exit(f"{name}: clips from {sources[0]} need a credit with {', '.join(CREDIT_FIELDS)}")


def render_sound(sound, base, folder, prefix: str):
    """Renders a sound's clips into folder as <prefix>bed.opus and <prefix>layer<i>-<j>.opus.

    Returns the Bed or None, the layers as (parameters, [Clip]) and the de-duplicated Credits.
    """
    folder.mkdir(parents=True, exist_ok=True)
    credits = []
    bed_result = None
    if "bed" in sound:
        bed = sound["bed"]
        frames = round((bed["length"] + bed["crossfade"]) * RATE)
        path = folder / f"{prefix}bed.opus"
        render(bed, base, frames, bed.get("channels", 2), BED_LOUDNESS, "", path)
        credits.append(credit(bed))
        bed_result = Bed(path.name, frames, round(bed["crossfade"] * RATE))
    layers = []
    for layer_index, layer in enumerate(sound.get("layer", [])):
        clips = []
        for clip_index, clip in enumerate(layer["clip"]):
            frames = round(clip["length"] * RATE)
            path = folder / f"{prefix}layer{layer_index}-{clip_index}.opus"
            fades = f",afade=t=in:d=0.005,afade=t=out:st={clip['length'] - 0.05:.3f}:d=0.05"
            render(clip, base, frames, clip.get("channels", 1), CLIP_LOUDNESS, fades, path)
            credits.append(credit(clip))
            clips.append(Clip(path.name, frames))
        params = {
            "min_gap": layer["min_gap"],
            "max_gap": layer["max_gap"],
            "min_gain_db": layer.get("min_gain_db", 0.0),
            "max_gain_db": layer.get("max_gain_db", 0.0),
            "max_pan": layer.get("max_pan", 0.5),
            "max_overlap": layer.get("max_overlap", 2),
        }
        layers.append((params, clips))
    return bed_result, layers, list(dict.fromkeys(credits))
