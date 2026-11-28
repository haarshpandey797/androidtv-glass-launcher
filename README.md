# Glass — a minimal Android TV launcher

A clean, fast home screen for Android TV: a **spotlight dock** of your favourite apps, a quiet grid of
everything else, a clock and greeting, live **nature wallpapers** fetched from Wikimedia Commons (the photos
Commons voted its best), and a gentle photo **screensaver** that never covers other apps. Built with plain
Android views — no Gradle, no launcher bloat.

![launcher](https://img.shields.io/badge/Android%20TV-launcher-black)

## Features

- **Spotlight dock:** up to 5 apps you pick, front and centre.
- **App grid** for the rest; apps you don't want can be hidden.
- **Live wallpapers:** a fresh random set of Commons *Featured* nature photos every week, or a fixed JPG, or
  plain black.
- **Idle screensaver:** after N minutes the home screen fades to just photos + a clock; it never covers a
  running app or an HDMI input.
- **Input switcher** (AV / HDMI) and a Settings shortcut.
- Optional soft **theme** (e.g. the included pink/unicorn theme) driven entirely from one config file.

## Configure

Everything you'd want to change lives in [`res/values/config.xml`](res/values/config.xml) — the dock apps,
the greeting name, wallpapers on/off, screensaver timeout, hidden apps, theme, etc. Edit it and rebuild.
The defaults ship with some example (Indian streaming) package names; swap in your own.

## Build

No Gradle — a JDK, `python3` and the Android SDK (platform android‑28 + build‑tools):

```bash
export ANDROID_SDK_ROOT=$HOME/Android/Sdk
./build.sh            # -> tv-home.apk   (first run makes a local debug key)
```

## Install & make it Home

```bash
adb connect <tv-ip>:5555
adb -s <tv-ip>:5555 install -r tv-home.apk
adb -s <tv-ip>:5555 shell cmd package set-home-activity tv.home.glass/.HomeActivity
adb -s <tv-ip>:5555 shell input keyevent KEYCODE_HOME
```

To go back to the stock launcher, `set-home-activity` to it and uninstall `tv.home.glass`.

## Permissions

`INTERNET` + Wi‑Fi/network state are used only to download the Commons wallpapers (about once a week);
`ACCESS_COARSE_LOCATION` is only because Android 9 hides the Wi‑Fi network name otherwise. Turn wallpapers
off in config and none of it is used. No analytics, nothing else leaves the device.

## Notes

- `keystore/`, `build/`, `debug.keystore` and `*.apk` are git‑ignored; the first build makes a throwaway key.
- Font: Outfit (OFL) is optional — see [`assets/README.md`](assets/README.md); it falls back to the system font.

## License

MIT — see [LICENSE](LICENSE).
