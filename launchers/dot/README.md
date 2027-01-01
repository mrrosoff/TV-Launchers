# Dot

An LED dot-matrix home screen for Android TV / Google TV. Kotlin, Android 8 and up.

- **Wheel:** apps on an endless arc in their brand colours. Up/Down spin, OK opens, hold OK for settings.
- **Time and weather:** from Open-Meteo, located by IP.
- **Remote:** on Home, Input opens an Inputs menu and the gear opens Settings.
- **Photos:** Back on Home starts the TV's screensaver now; on Google TV that's Ambient mode's Google Photos
  slideshow. Home going idle starts it too (Home screen settings → *Photos when idle*).
- **Idle:** after 90 seconds untouched, the photos start; with *Photos when idle* off, or no screensaver,
  everything but the clock fades and the clock moves to the middle.
- **Background and themes:** a slow dot-grid wave, burn-in drift, and seasonal themes (`src/data/Occasions.kt`).
- **New Year's Eve:** the greeting counts down to midnight, the clock counts the last minute's seconds, and then
  fireworks. Home doesn't go idle from ten minutes before midnight to ten after.

## Home Assistant

Optional. Set `ha_url` and `ha_token` (a long-lived access token) in the TV's `personal.properties`, plus:

- **Lights:** `ha_lights=light.a,light.b` tints them in each app's colour while the wheel spins, and fades
  them back when an app opens or the TV turns off.
- **Movie mode:** `ha_movie_lights` dim to 30% while one of `tv.properties`' `movie_apps` is on, and fade
  back when you leave it or turn the TV off.
- **Laundry:** `ha_washer` and `ha_dryer` (sensors that turn `done`) show a five-second banner over any app.
  A washer finishing while the dryer runs waits, and becomes "Laundry done" when the dryer finishes. The
  dryer's own banner waits while one of `tv.properties`' `movie_apps` is on.
- **3D printer:** `ha_printer`, a Bambu Lab printer's entity prefix in [ha-bambulab](https://github.com/greghesp/ha-bambulab)
  (as Muni-Display's `HA_PRINTER`: `basement_greedo` for `sensor.basement_greedo_print_status`). "Print done"
  waits out a movie like the dryer; "Print failed" shows at once.
- **Progress:** while the washer, dryer or printer runs, Home shows a ring of dots for each under the weather,
  filling as it goes, with the time left inside, from the same entities as Muni-Display. Laundry past its
  expected time counts minutes over, red from 10 over; a print stopped for help (out of filament, a clog) is red.
  Finished laundry stays as a full "Done" ring until the machine is emptied (its sensor leaves `done`).
- **Now playing:** `ha_speaker`, a `media_player` (a Sonos), shows the song (album art, title, artist) low in
  the middle of the screensaver's photos, and music starting while Home is on screen starts the photos. A
  soundbar playing the TV's own sound isn't music. For the OLED the card is dimmed, moves
  one pixel a minute, fades out between songs and leaves six seconds after the music stops. While music plays over the photos the
  TV stays out of standby; its standby countdown starts again when the music stops, and four hours after the
  music started the TV sleeps regardless. It draws through `KeyService`, so the
  remote-button service must be on, as for the banners.
- **Soundbar volume:** `ha_soundbar`, the `media_player` of a Sonos on HDMI ARC, takes the remote's volume: 2 a
  press, with Dot's own display instead of the TV's (bottom left, or top left over the photos). While it does, the TV's HDMI-CEC volume control is off
  (Android 12 only). The TV gets it back if Home Assistant doesn't answer, sound goes to the TV's speakers, or
  *Soundbar volume* is off in Home screen settings. Setting an exact volume by voice isn't passed on.

New integrations go in `src/homeassistant/`.

## Build

`./install.sh tvs/<tv>` from the repo root, or `./gradlew assembleRelease -Ptv=../../tvs/<tv>`.

Tests: `./gradlew testReleaseUnitTest`; GitHub runs them and a generic build on each push.

Preview a theme: `tools/tv.py 'am start -n dev.mrrosoff.tv.dot/.home.MainActivity --es preview_theme halloween'`
(`newyearseve` counts down from 75 seconds). It lasts until Home is left.
