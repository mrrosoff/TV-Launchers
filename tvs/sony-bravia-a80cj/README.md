# Sony BRAVIA XR-65A80CJ

65" OLED, platform BRAVIA_VH2, Google TV / Android 12 (API 31), build `BRAVIA_VH2_M_UC-user 12
STT2.230505.001.S136`, US firmware. Set up 22 Oct 2026.

| File | |
|---|---|
| `tv.properties` | What the launchers and scripts need to know about this TV |
| `debloat.txt` | The 26 packages disabled, grouped, with what was kept and why |
| `factory-disabled.txt` | The three packages Sony ships disabled; `revert.sh --all` leaves them alone |
| `personal.properties` | Gitignored: birthdays (see `personal.properties.example`) |
| `original-state/` | Gitignored (it holds the serial number): the raw snapshot from before any change |

```sh
TV_HOST=<tv ip> tools/disable.sh tvs/sony-bravia-a80cj/debloat.txt
TV_HOST=<tv ip> ./install.sh tvs/sony-bravia-a80cj
```

## The TV as it was before any change

| | Original value | Put it back with |
|---|---|---|
| Home | `com.google.android.apps.tv.launcherx/.home.HomeActivity` | `./revert.sh tvs/sony-bravia-a80cj` |
| Disabled packages | the three in `factory-disabled.txt` (Sony's own) | leave these disabled |
| Display | physical 3840x2160, override 1920x1080 (Sony's own UI setting), density 320, no forced density | nothing was changed |
| Private DNS | not set (Android default, automatic) | `tools/tv.py 'settings put global private_dns_mode opportunistic'` |

## Things a revert cannot bring back

- **The hidden Wi-Fi network saved during first setup.** Disabling the setup wizard deletes the networks it
  saved; re-enabling it does not restore them. Re-join it in **Settings → Network & Internet**.
- **The stock home screen's layout** (app order, hidden rows) may reset to Google TV's defaults.

If the TV ever fails to show a home screen, **Settings** is still reachable from the remote's gear button, and
a factory reset (**Settings → System → About → Reset**) undoes everything, along with your sign-ins.

## Remote, Cast and AirPlay

- **Remote:** the voice remote ("SONY TV VRC 001") sends scancode `0x233` for Input and `0xc3` for the gear;
  the Netflix button sends `KEY_ASSISTANT`. Every button works with the stock launcher disabled.
- **Google Cast works** with the setup wizard disabled, including after a reboot: unlike a Chromecast, this
  BRAVIA doesn't need the wizard for Cast credentials, so no workaround such as castfix is needed. Sony's
  system service logs a harmless retry while the wizard is off (about 0.1% of one CPU core).
- **AirPlay:** Sony's receiver runs and advertises itself, but refused connections at its access check
  (`acl=1`) before any stream started; nothing in `debloat.txt` is involved. The likely fix is **Settings →
  Channels & Inputs → Apple AirPlay & HomeKit → Allow access → Everyone on the same network**. Its settings
  screen covers Home if opened over ADB; `am force-stop com.sony.dtv.airplayapp` clears it.
- **Voice search:** the remote's mic button goes straight to the Google Assistant over Bluetooth, never
  through the key system, so no app can intercept it. Commands that name an app work — "open YouTube", "play
  Ted Lasso on Apple TV". A bare title ("Ted Lasso") does not: the Assistant hands those to Google TV's own
  launcher directly rather than sending an Android intent anything could catch, and that launcher is disabled,
  so it answers "can't process request". Re-enabling the launcher doesn't help — on this firmware it always
  wins Home (see below), so turning it on takes Home back from Dot. Naming the app is the clean workaround;
  Dot ships no voice search of its own.
- **Screensaver and standby:** Google TV's ambient screensaver starts after 10 minutes idle and the TV goes to
  standby after an hour (raised from 30 minutes: `tv settings put secure sleep_timeout 3600000`). Music on the
  living room speaker holds standby off while the photos are up; see Dot's README.
- **Screensaver albums:** Ambient mode shows Google Photos albums, but its album picker needs Google's launcher.
  With `launcherx` off, **Adjust albums** closes before it draws, and the Google Home app can't find the TV
  because `setupwraith` is off too. To change albums, turn both on for a few minutes:

  ```sh
  tv() { TV_HOST=<tv ip> tools/venv/bin/python -I tools/tv.py "$@"; }
  tv pm enable com.google.android.apps.tv.launcherx
  tv pm enable com.google.android.tungsten.setupwraith
  ```

  Then on the TV go to **Settings → System → Ambient mode → Adjust albums**. It may ask for your Google
  password, and the first few tries can fail with "Unable to load content"; keep retrying. The choice is saved
  to the Google account, so it stays after both are turned off again. Don't press Home meanwhile: it opens
  Google's launcher instead of Dot. Then turn both off and make Dot Home again:

  ```sh
  tv pm disable-user --user 0 com.google.android.apps.tv.launcherx
  tv pm disable-user --user 0 com.google.android.tungsten.setupwraith
  tv cmd package set-home-activity --user 0 dev.mrrosoff.tv.dot/.home.MainActivity
  tv input keyevent KEYCODE_HOME
  ```

  Photos added to a chosen album appear without any of this; only changing which albums needs it.

## Home screen and root

Dot runs as Home, but it isn't the *true* default. Google's launcher (`launcherx`) is a privileged system app
that declares a higher Home priority than any sideloaded app can, and Android's activity resolver always picks
the highest priority — `cmd package set-home-activity` and the role APIs don't override it. So with `launcherx`
disabled Dot gets Home; with it enabled `launcherx` takes it back. You can't keep `launcherx` only for its
Assistant search without it also reclaiming Home. A same-named replacement is rejected (signature mismatch —
it's signed with Sony/Google's key), as the `pm install` test confirmed.

Getting underneath this would need root, and there's no legitimate path to it on this panel: it's a `user`
release-keys build with a locked bootloader and no Sony unlock — the manufacturer never shipped one for this
model (DRM and verified-boot requirements). That's the ceiling, not a setting that's hidden. Everything here
works at the user level: `pm disable-user`, `WRITE_SECURE_SETTINGS`, an accessibility service, a sideloaded
launcher. The only things the lock genuinely costs are Dot winning Home outright and a flash-free bare-title
Assistant search. A separate box with an unlockable bootloader (e.g. an Nvidia Shield) would clear both, at
the cost of an HDMI device instead of the TV's own OS.
