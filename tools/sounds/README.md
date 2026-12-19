# Bundled sounds and sound packs

Recorded sounds are built from Freesound recordings licensed under CC0 1.0, CC BY 3.0 or CC BY 4.0. `sounds.toml`
lists them; two scripts turn the list into Opus files in `app/src/main/assets/sounds` and the matching catalog
entries.

## Regenerating

Requires Python 3.11 or later and ffmpeg with libopus.

```sh
export FREESOUND_API_KEY=...   # https://freesound.org/apiv2/apply
python3 tools/sounds/fetch.py
python3 tools/sounds/process.py
./gradlew spotlessApply
```

- `fetch.py [TOML file]` downloads the metadata and the high-quality Ogg preview of every referenced recording into
  `tools/sounds/cache/` and rejects recordings under other licenses. It reads `sounds.toml`, or the `pack.toml` of a
  sound pack.
- `process.py` writes the Opus files, `app/src/main/java/com/nordinary/hush/engine/RecordedSounds.kt` and
  `app/src/main/res/values/strings_recorded_sounds.xml`. It validates `sounds.toml` before writing anything and
  fails when the bundled sounds exceed 18 MiB.

Different ffmpeg or libopus versions encode slightly different files.

## Format

```toml
[[sound]]
id = "water.rain_light"        # family.name in lowercase; stored in presets, never change it
name = "Light rain"
description = "Soft, steady rain on leaves."
group = "WATER"                # WATER, NATURE, PLACES or HOME
icon = "ic_sound_rain"         # drawable name
                               # a sound needs a bed, at least one layer, or both

[sound.bed]                    # optional looping bed
freesound = 123456
start = 2.0                    # seconds into the recording, default 0
length = 60.0                  # loop length in seconds
crossfade = 4.0                # seconds of extra tail, crossfaded into the head by the app; at most length;
                               # length and crossfade together last at most 600
channels = 2                   # default 2
gain_db = 0.0                  # level relative to -23 LUFS, default 0

[[sound.layer]]                # optional, repeatable: one-shots at random times
min_gap = 8.0                  # seconds between event starts
max_gap = 25.0
min_gain_db = -6.0             # random level per event, both default 0
max_gain_db = 0.0
max_pan = 0.6                  # random stereo position in [-max_pan, max_pan], 0 to 1, default 0.5
max_overlap = 2                # events that may sound at once, 1 to 32, default 2

[[sound.layer.clip]]           # repeatable
freesound = 234567             # or file = "path" or lavfi = "ffmpeg source", see Clip sources
start = 12.5                   # default 0
length = 3.0                   # 0.1 to 600
channels = 1                   # default 1
gain_db = 0.0                  # level relative to -20 LUFS, default 0
```

Beds are normalised to an integrated loudness of -23 LUFS and layer clips to -20 LUFS; both are limited to a sample
peak of -1 dBFS before encoding. Stereo files are encoded at 80 kbit/s, mono files at 48 kbit/s.

## Clip sources

Every bed and clip takes exactly one source:

- `freesound = <id>`: a recording fetched by `fetch.py`, credited from its Freesound metadata.
- `file = "path"`: an audio file, relative to the directory of the TOML file.
- `lavfi = "..."`: an ffmpeg lavfi source, for synthetic audio.

`file` and `lavfi` sources need a credit table:

```toml
[sound.bed.credit]             # or [sound.layer.clip.credit]
title = "Night garden"
author = "Jane Doe"
license = "CC BY 4.0"
license_url = "https://creativecommons.org/licenses/by/4.0/"
url = "https://example.com/night-garden"
```

## Sound packs

A sound pack is a `.hushpack` file: a zip archive with `manifest.json` and Opus clips. Hush installs packs from its
pack index and from the latest release of a GitHub repository that has a `.hushpack` asset.

```sh
python3 tools/sounds/pack.py <pack dir> [output dir]
```

`pack.py` reads `<pack dir>/pack.toml`, renders the sounds with the rules above, writes
`<id>-<version>.hushpack` to the output directory (default `<pack dir>/build`) and prints the pack's index entry with
its size and SHA-256. Packs are limited to 200 sounds and 300 MiB, every text to 300
characters, and links are HTTPS. Freesound recordings of a pack are fetched first with `fetch.py <pack dir>/pack.toml`.
`test-pack` holds a synthetic pack.

```toml
[pack]
id = "night_garden"            # lowercase letters, digits and _, at most 40 characters; never change it
version = 1                    # increase for every release; Hush offers higher versions as updates
name = "Night garden"
description = "Crickets, a fountain and wind in the trees."
author = "Jane Doe"
homepage = "https://example.com" # optional

[pack.translations.de]         # optional, repeatable: name and description in one language
name = "Nachtgarten"           # by ISO 639 language code; Hush shows them in that app language
description = "Grillen, ein Brunnen und Wind in den Bäumen."

[[sound]]
key = "crickets"               # unique in the pack; stored in presets, never change it
name = "Crickets"
description = "Crickets on a warm night."
group = "NATURE"               # NOISE, WATER, NATURE, PLACES or HOME
icon = "wind"                  # optional, see the list below; default: the group's icon
                               # bed and layers as for bundled sounds

[sound.translations.de]        # optional, as for the pack
name = "Grillen"
description = "Grillen in einer warmen Nacht."
```

Pack sounds can use these icons: `airplane`, `alarm_clock`, `cafe`, `campfire`, `cat`, `city`, `clock`, `crickets`, `fan`, `forest`, `frogs`, `heart`, `home`, `ice`, `laundry`, `noise`, `ocean`, `pencil`, `rain`, `rain_heavy`, `rain_light`, `rain_window`, `rumble`, `shower`, `stream`, `surf`, `thunder`, `traffic`, `train`, `trees`, `waterfall`, `wind`.

A sound dropped in a new version is removed from presets when the update is installed.
