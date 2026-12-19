# Changelog

Every release requires Android 12 or later.

## Unreleased

- An alarm rings during a phone or internet call, at an eighth of its volume until the call ends. Another app that starts to play leaves a ringing alarm playing.
- When a second alarm rings over the first, the open alarm screen changes to the second alarm. Snooze and Dismiss apply to it.
- Alarms ring after a restart of the phone also before it is unlocked for the first time. They play the generated sounds of their mix, or the phone's alarm tone.
- An alarm that was due while the phone was off rings after the start if it is up to 10 minutes late. Otherwise a notification shows the missed alarm, and an alarm without weekdays turns off.
- An alarm with the phone's alarm tone ends the mix of an alarm that still rings. Both played at once before.
- The alarm list shows until when an alarm is snoozed. Its switch is on and ends the snooze.
- The sound editor stays open while it saves, so a recording that can't be saved is still there for another try.
- Hush starts playing in the background on Android 15 and later also when it was closed, such as when headphones connect.
- A paused mix lets other apps play at their full volume. A phone call during the fade-out no longer brings a paused mix back.
- Recording and the previews in the sound editor and the Freesound search pause the playing mix and other apps, which then play on. The editor's preview stops when Hush goes to the background.
- The skip buttons of the notification pass over mixes whose sounds are all missing.
- The fade preview in the settings plays only a mix that was playing, and a pause during it stays.
- The player opens closed for a new mix when it was open as the last one ended. Editing a mix without playable sounds doesn't open it.
- The screen stops winding down when the sounds stop before the sleep timer ends. The remaining time changes on the full second.
- The greeting, the night window and the times of the alarms are up to date when Hush comes back from the background.
- The sound search finds packs by their name in the app's language.
- Dialogs and their text stay open when the phone is turned.
- The app opens normally from the recent apps, instead of repeating the link or alarm it was first opened with.
- Screen readers announce the vibration of an alarm as a switch.
- The packs page shows every running download, also from a restored backup and without a connection to the catalogue. A cancelled download can be started again right away.
- Merging a backup updates an alarm with the same time and weekdays instead of adding a second one. Settings with invalid values are left out.
- Removing all app shortcuts also updates the menus of the mixes.
- Leftover files of cancelled downloads, restores and imports are deleted.

## [1.6.2](https://github.com/moonwhaler/hush/releases/tag/1.6.2) - 2026-12-18

- A snoozed alarm rings at the end of its snooze after Hush or the phone restarts, or the clock or the time zone changes.
- A repeating alarm rings on its next day also when another alarm rang over it.
- An alarm that is changed or turned off while it rings keeps that change after it is dismissed.
- The sleep timer and unplugged headphones leave a ringing alarm playing. An alarm rings at full main volume at the end of its volume increase, and the main volume returns to its earlier level afterwards.
- An alarm without a playable mix plays a generated sound when the phone's alarm tone is missing or can't be played.
- The alarm screen opens on every ring, also after a snooze, and closes when its alarm ends while the screen is off.
- Alarms set by other apps with an invalid time or weekday open the alarms tab instead of being saved.
- A new sound or recording is saved to the end when the editor is closed during "Saving the sound…". A finished recording opens in the editor when Android ended Hush in the background.
- Going back from a running recording or from a new recording in the editor asks before the recording is discarded.
- The sound editor keeps the chosen loop and crossfade when Android ends Hush in the background.
- Dragging the loop in the sound editor works at the very start and end of a recording, where it could close the app.
- A mix link with missing or invalid volumes shows a message instead of closing the app.
- Restoring a backup finishes in the background. Files that aren't backups are rejected also when they are large, and packs with an invalid address are left out of the pack download.
- The packs page opens with several packs from one GitHub repository, and the Freesound results with repeated entries.
- Hush may use more memory for long sounds. A sound that doesn't fit stops, and the rest of the mix plays on.

## [1.6.1](https://github.com/moonwhaler/hush/releases/tag/1.6.1) - 2026-12-18

- The player shows the mix's name, its status and the stop and play buttons beside the sleep-timer dial, so the volume and the sounds move up. With large text or on narrow screens the dial sits above them.
- The player and the other sheets follow a swipe down on their content at every height. Sheets about as high as the screen shook and stayed open. Sheets reach up to the status bar.
- The player pane on wide screens shows its titles and icons in a readable colour on the night-sky look in dark mode.
- The sleep-timer dial has a scale with marks every 10 minutes and the numbers 30, 60, 90 and 120, and a brighter ring. Without a timer its top reads 0. While the ring is dragged, the chosen time stands large in the moon.
- A tap on the ring or its numbers sets the sleep timer to that time.
- The player shows with a short movement of the handle how the ring is dragged, until a timer is set with the ring for the first time. The hint under the mix's name goes with it.
- Releases are signed with a release key of their own and install as an update over earlier releases. The certificate has the SHA-256 digest `3f57dff90dd831a2c7a555af40f17863e9e84b507c7ce66a66a0913559df8068`.

## [1.6.0](https://github.com/moonwhaler/hush/releases/tag/1.6.0) - 2026-12-17

- The player shows a sleep-timer dial: a ring around the moon whose arc is the time left, one turn being 2 hours. Dragging the ring sets the timer in 5-minute steps; dragging back to 0 turns it off. The moon's phase shows the share of the timer left since it was set.
- +5 min, Turn off and Stop after sit under the player's status line. The mini player shows a small ring and moon while a timer runs.
- The sound editor finds a seamless loop for new imports and recordings. It compares the tone and the volume over time at both ends of the loop, so swells, gusts and fades stay out of the seam. Tonal sounds are lined up sample by sample and get a short crossfade; noise gets a longer one.
- "Find loop" / "Try another" steps through up to six different loops and plays the seam of each. A chip rates the seam as Seamless, Smooth or Seam may be audible and explains why on tap.
- A released loop edge snaps to the best-matching point within 0.5 s.
- Loop crossfades keep a steady level for sounds whose two ends line up as well as for noise.
- The settings and remove buttons of the sounds in the player sit on the line of their volume slider.

## [1.5.0](https://github.com/moonwhaler/hush/releases/tag/1.5.0) - 2026-12-17

- Each sound in a mix plays at its own speed, from 50 % to 150 % in steps of 5 %. The Speed slider sits under the volume slider in a sound's sheet. Tapping the percentage resets it to 100 %.
- Recorded sounds (packs and own recordings) keep their pitch at any speed. Wind, Rumble, Surf and Rain scale all their motion, and slower rain falls more lightly. Pack layers of single sounds scale the gaps between them. Noises play at one speed.
- The tune button of a sound in the player opens its volume, speed, description and credits.
- A badge on the sound tile and in the player shows a speed other than 100 %.
- Mixes, alarms, Bluetooth auto-play, shortcuts, share links and backups keep the speeds. A speed change marks the playing mix as changed.

## [1.4.0](https://github.com/moonwhaler/hush/releases/tag/1.4.0) - 2026-12-14

- A paired Bluetooth audio device (headphones, speaker, car kit) can be attached to a mix. When the device connects, the mix plays, also with Hush closed, unless a mix is already playing.
- "Play on connect…" in a mix's menu picks the devices. Mix cards show the names of their devices.
- Settings › Automation turns the feature on or off and lists the devices with their mixes.
- Backups include the devices and the switch.
- Playing on connect needs the "Nearby devices" permission.

## [1.3.2](https://github.com/moonwhaler/hush/releases/tag/1.3.2) - 2026-12-10

- A saved mix stays linked while you change it in the player. Once its sounds or volumes differ, the player shows "Changed" with Revert, Save and "Save as new mix". Save writes the changes into the mix without asking for a name.
- Main volume and muted sounds are not part of a mix and do not count as changes.
- "Edit mix" in a mix's menu plays the mix and opens the player.
- Skipping to the next or previous mix from the notification works after the playing mix was changed.
- Undo after replacing a changed mix brings it back linked to its saved mix.

## [1.3.1](https://github.com/moonwhaler/hush/releases/tag/1.3.1) - 2026-12-10

- Settings › Backup & restore saves mixes, alarms, own sounds, favourites, settings and the list of installed sound packs into one zip file. The original audio of own sounds can be included; the Freesound API key is not.
- Restoring merges with what is on the phone, or replaces everything after a confirmation. Settings are restored on request, alarms come back as saved, and missing sound packs can be downloaded from the result. Mix files exported by earlier versions restore as mixes.
- Automatic backups write into a folder of your choice, daily or weekly, only when something changed, and keep the newest three. A failed backup shows on the page, and two in a row post a notification.
- Moving to a new phone with Android's device transfer carries Hush's data along.
- The Export and Import rows on the Mixes settings page are replaced by the backup.

## [1.3.0](https://github.com/moonwhaler/hush/releases/tag/1.3.0) - 2026-12-10

- Own sounds are trimmed on a touch waveform: drag the loop's edges, slide the loop, pinch to zoom, double tap to switch between the whole file and the loop. Released edges move to a nearby quiet moment, new sounds start with the longest loop in the audible part of the file, and "Smooth loop point" finds the end that blends best into the start. The preview starts just before the loop point and its playhead follows the audio that is heard.
- The sheet of an own sound has one play button and Edit and Delete rows; renaming happens in the editor, whose Cancel and Save buttons stay above the keyboard.
- Settings has a Sounds page with the sound packs, the own sounds by source and the Freesound key. The add-sounds sheet and the "My sounds" header link to it.
- Tapping a paused mix resumes it. Mix cards keep their height while playing, and deleting a mix mentions its shortcuts only when it has any.
- Muted sounds in the player show a crossed-out speaker badge; every sound shows a speaker badge on its mute button.
- Alarm times can be typed from the keyboard, and an expanded alarm shows its label once.
- Detail screens keep a clear top bar while scrolling, the colour palettes sit in a grid, and About lists the recordings under their pack.
- The English texts call saved mixes "mixes", German texts are shorter, and sound tile labels break only between words.

## [1.2.2](https://github.com/moonwhaler/hush/releases/tag/1.2.2) - 2026-12-10

- Editing a saved mix lasts while the player is closed: the player's "Add a sound" row opens the sounds tab, and the player and mini player show "Editing" until the mix is saved or discarded.
- While editing, the player offers Discard (Done when nothing changed) and Save; otherwise Random mix and Save as preset, and a saved mix shows "Saved".
- The sleep timer durations form an even grid, the main volume shows its percentage, and the player fades at its top edge when scrolled.

## [1.2.1](https://github.com/moonwhaler/hush/releases/tag/1.2.1) - 2026-12-10

- The morning and midday skies are warmer: in dark mode the morning runs from deep blue to an apricot horizon and midday from deep blue to a honey-gold horizon; in light mode the morning is peach and rose and midday runs from sky blue to warm sand. Warm tones stay warm on every palette.
- The Sounds tab has a button next to search that collapses all sound groups, or expands them all when every group is collapsed.

## [1.2.0](https://github.com/moonwhaler/hush/releases/tag/1.2.0) - 2026-12-10

The night-sky look follows the time of day.

- **Morning** from 5:00: a cool sky over a warm horizon, a low sun glow and the last stars fading.
- **Midday** from 11:00: a calm blue sky with a pale glow high up.
- **Dusk** from 17:00: violet over ember, a low amber glow and the first stars.
- **Night** from 21:00: the star sky.

Each phase blends into the next over the hour around its start, takes on a little of the palette's colour, and comes deep in dark mode and pale in light mode. Faint haze drifts across the sky, and a mist lies along the horizon at dawn and dusk. On pure black the sky stays black with fainter light.

In the morning and at midday the player shows a sun that sets behind a horizon line as the sleep timer runs out; from dusk on the moon returns.

Settings → Appearance → "Sky follows the time of day" turns it off and keeps the night sky all day.

## [1.1.1](https://github.com/moonwhaler/hush/releases/tag/1.1.1) - 2026-12-10

- In German the tagline reads *Geschichten auf dem Weg*.

## [1.1.0](https://github.com/moonwhaler/hush/releases/tag/1.1.0) - 2026-12-10

*Stories on their way.*

- The intro brings in the name and the tagline under the logo once the moon and the waves are drawn.
- The About page shows the tagline and describes Hush as an app to mix ambient sounds into calm sound environments for sleep, focus and relaxation.
- In German the tagline reads *Geschichten sind unterwegs*.

## [1.0.1](https://github.com/moonwhaler/hush/releases/tag/1.0.1) - 2026-12-10

- The small sky on each mix card runs as a diagonal gradient from a deep colour to a horizon glow in the bottom end corner, in colours from the theme's palette and the mix's sounds.
- The card skies are translucent, so the sky behind the cards shows through.
- Pale palettes, such as colours from the wallpaper, still give coloured skies.

## [1.0.0](https://github.com/moonwhaler/hush/releases/tag/1.0.0) - 2026-12-10

Hush 1.0.0 mixes ambient sounds into calm sound environments for sleep, focus and relaxation.

- Generated noises and recorded sounds play side by side at their own volumes; slide sideways on a playing sound to change its volume.
- Mixes are saved as presets, each shown with a small sky in the colours of its sounds.
- A sleep timer winds the screen down before playback stops, and alarms wake you with a preset.
- Sound packs from the built-in list or any GitHub repository add recorded sounds; Freesound search and your own recordings and audio files add more.
- A night-sky look with stars, a moon player and frosted bars, or a flat look; light and dark themes, colour palettes and contrast levels.
- English and German.
