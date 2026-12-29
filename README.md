<div align="center">

<img src="docs/assets/icon-512.png" width="96" alt="">

# Free My TV Enhanced

**A fast, ad-free home screen for Google TV and Android TV — combining [Free My TV](https://github.com/simbasjungles/free-my-tv) with [Weatherglass TV](https://github.com/faizaldjoo/weatherglass-tv) and enhanced multi-camera CCTV.**

Live weather sky, Lite aurora theme, multi-camera RTSP CCTV (popup, fullscreen, 2×2 grid & QR setup), TV diagnostics, optional LAN phone control, offline prayer times, and daily FX rates.<br>
Open source. Zero ads. One button to undo.

[**freemytv.io**](https://freemytv.io) · [Install](#install) · [LG TVs](#lg-tvs-webos) · [Samsung TVs](#samsung-tvs-tizen) · [Any TV](#any-tv) · [Make it yours](#make-it-yours)

<img src=".github/preview.webp" width="880" alt="The Free My TV home screen: a glass shelf of apps, trending picks, and a drawer with the weather and crypto prices">

</div>

## Enhanced Highlights

- **Multi-Camera CCTV System** (*Settings → CCTV Cameras*):
  - Up to **8 RTSP cameras** stored privately on the TV (credentials are masked in the UI and excluded from unencrypted backups).
  - Pure-Java **RTSP/RTP client** supporting H.264 & H.265, Basic & Digest MD5 authentication, vendor sub-stream auto-detection (Eyesec, Hikvision, Dahua/Amcrest, Reolink, Tapo/Vigi, Uniview/Axis), and **HTTP/HTTPS JPEG snapshot** previews.
  - **Built-in live viewer** with floating popup & edge-to-edge fullscreen modes (no VLC required), exponential-backoff auto-reconnect, `◀`/`▶` camera switching, **`▲`/`▼` 2×2 overview grid**, rotation (`0°/90°/180°/270°`), live HUD, and auto-close timer.
  - **Hold OK on a CCTV shelf tile** for quick actions (*Live popup*, *Fullscreen*, *All cameras*, *VLC*, *Refresh still*, *CCTV Cameras*).
  - **QR-code phone setup** to paste long RTSP URLs from your phone, plus a built-in **Test connection** probe (codec, auth type, resolution, latency).
- **Weatherglass Themes & Sky Preview** (*Settings → Weatherglass Theme*):
  - **Three themes:** *Original* (Free My TV), *Live wallpaper* (painted **Ink Mountains** following real weather and sunrise/sunset with clouds, rain, raindrops on glass, lightning, fog, stars, and parallax), and *Lite* (ultra-low-memory static aurora with live RAM/storage/CPU stats capsule).
  - **Sky preview** for any weather and time of day, **Sky motion**, **Wallpaper look** (*Auto* / *Light* / *Dark*), **Glass style** (*Frosted* / *Transparent*), and **Clock widget size** (*Small* / *Medium* / *Large*).
  - Full-color glass weather icons, city location pin, and animated waving-hand greeting.
- **TV Status & Care Actions** (*Settings → TV Status*): Live RAM (with app PSS share), storage, uptime, Wi-Fi/Ethernet signal (bars, dBm, band), ADB-sampled CPU %, plus *Free memory*, *Clear caches*, *Restart home screen*, and double-OK *Reboot TV*.
- **Optional LAN Control Page** (*off by default*): Pair your phone with a 4-digit code at `http://<TV_IP>:8765` for a remote D-pad, text input, TV status, app launcher, care actions, and multi-camera CCTV previews.
- **Offline Prayer Times & Daily FX Rates** (*off by default*): Zero-network prayer calculator with **6 global methods** (Karachi, MWL, ISNA, Umm al-Qura, Egyptian, Kemenag), optional Hanafi Asr, and a 5-prayer drawer card; plus optional daily exchange rates from `frankfurter.dev` with green/red change dots.

## What you get

- **No ads.** No sponsored rows, banners or autoplaying promos. Not one.
- **Your apps, front and center.** The streaming apps you actually use, on a glass shelf. Pick them and their order right on the TV, or (on Google TV and Android TV) let the one you opened last come first. There the shelf can also hold Live TV or an HDMI input (a console, a cable box): *Free My TV* → *Shelf* lists the TV's inputs after the apps, off until you pick one.
- **Trending, not sponsored.** Three fresh picks every hour (up to six, in Home Settings) from what's trending this week and the latest releases, only from apps you already have, and from the services you choose. The focused one opens wide and the others show their posters. Movies and Shows get their own tabs, and on Google TV your own [Plex library](#your-plex-library-optional) can join in. Rather have a calm screen? *Home Settings* → *Top of the screen* → *Clock* puts a big clock there instead.
- **Continue Watching** (Google TV and Android TV). *Home Settings* → *Top of the screen* puts what you left halfway in your apps on top, with its progress, and OK picks it up in its app. Apps that keep their own history instead (SmartTube's *History* row) show their latest videos there too, in the order you last opened them from Free My TV. Or a big clock, or the picks. With the picks or Continue Watching on top, *Home Settings* → *Small clock* keeps the time at the top right, next to the round buttons (on LG and Samsung too; off until you turn it on). On Google TV and Android TV its second value, *On, with the weather*, puts the weather beside it (`☁ 14°  20:35`) while the weather widget is on, so it shows on the main screen with Continue Watching or the picks on top, not only in the drawer. Signed in to Plex (*Continue Watching apps* → *Plex* → *Sign in*, a code you type at plex.tv/link), what your own Plex server has in progress joins the row by when you last watched it, and your Plex Watchlist comes last: Plex shares its row with the TV only on Google TV, so Android TV models (a Sony BRAVIA) never get it otherwise. With Plex Home, the row is the account that typed the code, whichever profile is picked in Plex.
- **Your TMDB key from your phone.** *Home Settings* → *TMDB key* shows a QR code: scan it and paste the key. On LG and Samsung, type it with the remote, or turn on *Picks without a key* for shows from TVmaze.
- **Weather and markets, one press away.** The hour-by-hour forecast (or the next 5 days), sunrise and sunset, and live crypto prices; on LG and Samsung, also rain in the next two hours, the UV index and the air quality.
- **Live TV or your box on HDMI, one press away.** *Home Settings* → *Live TV button* picks what the first top button opens: Live TV, as before, Samsung TV Plus (on a Samsung that has it), or one of the TV's HDMI inputs, shown under the name you gave the input on the TV when it has one (or, on Google TV, Android TV and Fire TV, the name of the device on it). *Home Settings* → *Inputs* picks which inputs the drawer shows, and in what order: OK shows or hides one, ← → moves it, Live TV included — so a TV with no antenna can take its tile out. On Google TV and Android TV, *Settings* → *Inputs* does the same. On TVs built on a CVTE board whose firmware gives Android no list of inputs (many no-name sets), Live TV, AV and the HDMI ports come from the TV's own list where Free My TV is the home screen; the one tested is among the CVTE sets where the switch still refuses (see *Any TV*).
- **Back to Free My TV when an app closes** (LG). An app you close would leave you on the TV's own home screen. *Home Settings* → *Return to Free My TV* brings Free My TV back by itself, for apps opened from it and closed within 15 minutes. Off until you turn it on (the TV may ask you to allow it), and offered where the app list comes from the TV's remote control API (webOS 6 and newer). Tried on one LG with webOS 7.6.
- **What's playing.** Music, a podcast or the radio going on in the background shows on the home screen and the screensaver: the title, the artist and the app, from any app that tells Android what it plays (*Home Settings*, off until you turn it on).
- **The status at a glance, and a mouse** (Google TV and Android TV). *Home Settings* → *Status icons* puts Wi-Fi or Ethernet, Bluetooth audio and a USB drive at the top of the home screen; off, nothing listens for them. A mouse or an air-mouse remote works too: hover moves the focus, the wheel scrolls, a click picks.
- **Bluetooth speakers in the drawer** (Google TV and Android TV on Android 14 or newer, in Free My TV mode). *Home Settings* → *Bluetooth audio* adds a group to the bottom drawer with the speakers and headphones paired in TV Settings: OK connects or disconnects one, and a dimmed tile is not connected. No discovery and no pairing, and off, nothing runs. Android only lets the TV's own ADB connect a paired device, so it needs Free My TV mode, and before Android 14 not even that reaches the speakers (the row says so there); it speaks A2DP only, so earbuds that connect over LE Audio alone show as not connected. Tested on one TV so far, a TCL on Google TV 14.
- **Your choices, in a file** (Google TV and Android TV). *Home Settings* → *Export settings* saves what you chose (language, shelf, Top Buttons, Remote Buttons, city, widgets…) to a file, and *Import settings* puts it back: after a reinstall, a factory reset, or on another TV. An uninstall or a reset takes the file with it, so take it to your computer first: `python3 tools/settings.py <TV IP> pull`, and `push` sends it back. Import makes the TV match the file (what it doesn't name goes back to its default), and Remote Buttons come along only to a TV with the same remote. Keys and tokens, photos and a running sleep timer never go in it; your city does, so mind where you share it.
- **Light by day, dark by night.** It follows your city's real sunset, the way your phone does. Or pick *Schedule* in *Home Settings* → *Theme*, and it's dark between two times you set (*Dark from*, *Dark until*, in steps of 30 minutes, also across midnight; 19:00 to 6:30 until you change them). *Home Settings* → *Background blur* sets how soft the focused pick's photo is behind the home screen: Low lets its shapes show, Medium is how it always was, High leaves only its colors. *Off* shows the photo itself, under the same veil that keeps the text readable, and does the same for *My Photos* on Google TV; it takes a little more of the TV's memory, so Medium stays the choice until you change it.
- **Burn-in protection** (Google TV and Android TV). *Home Settings* → *Burn-in protection* makes the home screen's clock, cards and icons, and Free My TV's settings, shift a few pixels every minute and a half, so they don't leave a ghost on OLED and plasma TVs. The background stays. Off until you turn it on.
- **A screensaver to match.** Full-screen photos of the picks with a big glass clock. On LG and Samsung, *Home Settings* → *Screensaver* can make it a large clock with the weather instead, drifting slowly so it doesn't burn into OLED screens. Optionally (*Watch from the screensaver*, in Home Settings), OK opens the title on screen in its app, and any other button just closes it.
- **Dimming for a dark room** (LG and Samsung). *Home Settings* → *Dim* darkens Free My TV's own screens, not the apps you open: low, medium, high, or automatic (medium from 22:00 to 07:00). Off until you pick it.
- **Your own photos** (Google TV and Android TV). Send them from your phone with a QR code, or from your computer (up to 100): the screensaver shows them, and without picks one is the home screen's background each hour. *Home Settings* → *My Photos* opens them all: their order, how long each one shows, which stay out of the screensaver and which one stays behind the home screen.
- **Fast.** 60 fps, every frame in 16.6 ms, on the TV's own chip. The home screen uses 96 MB of memory instead of 242 MB (−60%).<br><sub>Measured on a 98″ TCL Google TV running Android 14.</sub>
- **Set up on the TV.** Language, your city, temperature, theme, how many picks and which streaming services they come from, the weather and prices cards, the forecast's hours or days, which coins, and the apps on the shelf, in Free My TV's own settings.
- **Safe.** No root. Nothing is uninstalled. One button brings back the factory home screen.

## Install

About ten minutes. You need a Google TV or Android TV (Android 8 or newer) and a computer on the same Wi-Fi. The APK goes on the TV, not on your phone (on a phone, the settings say so and nothing switches).

### The easy way: an AI assistant

1. **On the TV**, turn on developer mode: Settings → System → About → press *Android TV OS build* 7 times. Then Settings → System → Developer options → turn on **USB debugging**. Write down the TV's IP address (Settings → Network & Internet).
2. **On your computer**, open an AI coding assistant ([Claude Code](https://claude.com/claude-code), Codex or Antigravity) and say:
   > Install Free My TV (github.com/simbasjungles/free-my-tv) on my TV at 192.168.1.50. I live in Lisbon.

   It downloads the code, installs the tools it needs, builds the app and puts it on your TV, and asks before anything important. Swap in your TV's IP and your city.
3. **On the TV**, open *Free My TV* → *Home Screen* → *Free My TV*. That's when the TV asks *Allow USB debugging?* for Free My TV: tick *Always allow* and accept.

### The ready APK

No tools to install besides adb. The APK on the [latest release](https://github.com/simbasjungles/free-my-tv/releases/latest) has no TMDB key: add yours on the TV for the picks (*Home Settings* → *TMDB key*, [below](#the-tmdb-key)). It takes your city from the TV's time zone (change it in *Home Settings* → *City*).

If you built Free My TV yourself before, switch back to *Original* and uninstall it first: your build and the release are signed with different keys. To keep your choices (your build needs to be 2.0 or newer for this): *Home Settings* → *Export settings* and `python3 tools/settings.py <TV IP> pull` before the uninstall, then `push` and *Import settings* on the release.

1. **On the TV**, do step 1 above.
2. **On your computer**, download `FreeMyTV.apk` from the release and install it:
   ```bash
   adb connect 192.168.1.50:5555
   adb install -r FreeMyTV.apk
   ```
   On Android 14, Google Play Protect may hold the install with *Risky app blocked*: choose *More details* → *Install anyway*. An update can also meet *Harmful app blocked* there (a Philips TV said it to 2.0 over 1.5, #611): *Install anyway* finishes it, and the file is ours when its SHA-256 is the one GitHub lists beside `FreeMyTV.apk` on the release's page.

   Install it with adb like this, not by opening the APK on the TV: from a file manager or a browser, Play Protect can refuse it outright with *App blocked to protect your device* (in some countries it blocks sideloaded apps that have an accessibility service or a notification listener, which Free My TV uses for the remote's buttons and Now Playing; #378).

   On TCL TVs, also let it run in the background (TCL blocks it by default, and the switch never starts). An uninstall takes the permission back, so run it again after every new install:
   ```bash
   adb shell "appops set io.freemytv AUTO_START allow || appops set io.freemytv APP_AUTO_START allow"
   ```
3. **On the TV**, do step 3 above.

For the picks, add your TMDB key in *Home Settings* → *TMDB key* (below).

**Updates come to the TV.** Once a week the APK from the release looks for a newer release and downloads it; the home screen then says so once, and *Home Settings* → *Updates* installs it through Android's installer, which asks first (and, the first time, asks to allow Free My TV to install apps). OK on *Updates* also checks right away. The download must come from this repository's releases, match the size and SHA-256 GitHub lists, be newer, and be signed with the project's key. A build you made yourself checks only when you press *Updates*, and only says when a new version is out: build it again to update. *What's new*, the row under it, shows that release's notes on the TV, in English, with a small dot until you open them; they come with the same weekly check, so nothing else is asked for.

### The manual way

1. **On the TV**, do step 1 above.
2. **Tools:** a JDK (17+), the Android SDK command-line tools (build-tools 34, platform android-34) and adb. On a Mac:
   ```bash
   brew install --cask temurin android-commandlinetools android-platform-tools
   sdkmanager "build-tools;34.0.0" "platforms;android-34"
   ```
   On Linux, get OpenJDK 17, Android's command-line tools and adb from your package manager, then run the same `sdkmanager` line. On Windows, use Git Bash (which Claude Code uses there) or WSL.
3. **Build:**
   ```bash
   ./build.sh
   ```
   The first run creates `config.properties`. Set your city and your [TMDB key](#the-tmdb-key) there, then run it again.
4. **Install:**
   ```bash
   adb connect 192.168.1.50:5555
   adb install -r FreeMyTV.apk
   ```
   If the install seems stuck, look at the TV: on Android 14, Google Play Protect may hold it with *Risky app blocked* ("built for an older version of Android"), since Free My TV targets Android 13. Choose *More details* → *Install anyway*. Updates don't ask that again, but one can meet *Harmful app blocked* (#611): *Install anyway* there too.

   Chromecast with Google TV on Android 14 keeps port 5555 closed even with USB debugging on: turn on *Wireless debugging* (Developer options), pair with `adb pair <address:port> <code>`, then run `adb tcpip 5555` over that connection. Port 5555 closes again at every restart, so after one, *Original*, the watchdog and the boot check can't reach ADB until you run `adb tcpip 5555` again (the pairing stays).

   On TCL TVs, also let it run in the background (TCL blocks it by default, and the switch never starts). An uninstall takes the permission back, so run it again after every new install:
   ```bash
   adb shell "appops set io.freemytv AUTO_START allow || appops set io.freemytv APP_AUTO_START allow"
   ```
5. **On the TV**, open *Free My TV* → *Home Screen* → *Free My TV*. The TV asks *Allow USB debugging?* once more, now for Free My TV itself: tick *Always allow* and accept. (Run `adb disconnect 192.168.1.50:5555` first: on Android 8 to 10 the TV can hand that answer to a computer that's still connected.)

   On some TCL TVs (Android 11, Realtek), a second background killer, TGuard, can stop the switch while it measures the original home screen: the settings screen closes and the TV's own home screen stays. Android runs the switch again by itself within a minute or two; then press Home: Free My TV opening means it went through.

   On one TCL (Android 11, MediaTek MT9221, firmware V8-T221T01), turning the TV off with the remote froze it in Free My TV mode while the TV's *Quick Start* (*Iniciar Rápido*) was on; with *Quick Start* off in the TV's settings, power works normally (#637).

## LG TVs (webOS)

The same home screen as an LG app: the picks, the glass shelf with your apps, the drawer with inputs, weather and prices, day and night, Home Settings and the shelf editor. It installs through LG's own Developer Mode, with nothing rooted or changed on the TV. LG's home screen stays where it is, and Free My TV is one press of a number key away (or in LG's app list, on remotes without them).

You need an LG TV (webOS 3 or newer) and a computer on the same Wi-Fi, with Python 3.

1. **On the TV**, open the LG Content Store and install **Developer Mode**. Sign in with a free [LG developer account](https://webostv.developer.lge.com), turn on **Dev Mode Status** (the TV restarts), then turn on **Key Server**. Write down the IP address and the passphrase it shows.
2. **On your computer**, get the code and build. `config.properties` works as for Google TV (your city, your [TMDB key](#the-tmdb-key)):
   ```bash
   git clone https://github.com/simbasjungles/free-my-tv && cd free-my-tv
   python3 webos/build.py
   ```
3. **Install.** The first time, it asks for the TV's passphrase; updates don't. On a TV that isn't 4K, it puts the app in at 1280 × 720, the size those TVs draw apps at:
   ```bash
   python3 webos/install.py 192.168.1.50
   ```
   If the passphrase won't go through (a Windows console, for one, hides what you type and takes no paste), add `--show`.

   `Couldn't copy it: … port 9922: Connection refused` with Dev Mode Status on? Some webOS 25 firmware (10.1.7 and 10.1.8) fetches the key but never opens the port the install goes through (#612, and LG's developer forum has the same reports with no fix yet): nothing installs through Developer Mode there until LG's firmware opens it.
4. **On the TV**, while Free My TV is open, hold a number key on the remote. From then on, that key opens it from anywhere. On a remote without number keys, open it from LG's app list on the home screen, like any other app.

With an AI assistant, say *"Install Free My TV (github.com/simbasjungles/free-my-tv) on my LG TV at 192.168.1.50. I live in Lisbon."* It builds the app and hands you the install command, so you type the passphrase yourself.

With the [webOS Homebrew Channel](https://github.com/webosbrew/webos-homebrew-channel), you can skip the computer: add the repository `https://freemytv.io/webos/apps.json` in the Channel's settings, and Free My TV shows up in its list. That's the release build: it takes the city from the TV's time zone (change it in *Home Settings* → *City*), and for the picks you type your [TMDB key](#the-tmdb-key) in *Home Settings* → *TMDB key*. If you installed your own build, don't update it from there, or the release replaces it. On some LG TVs that aren't 4K, that build fills only the top-left part of the screen: `install.py` puts it in at the right size there.

On webOS 6 and newer, LG doesn't let apps installed through Developer Mode see which apps the TV has. Free My TV then shows the well-known ones it finds (Netflix, YouTube, Prime Video, Disney+, Apple TV, Plex and more) and asks the TV, once, for the access LG's phone app uses: a message on the TV asks whether to allow Free My TV. Allow it, and from the next start all your apps show, with their icons. On some 2024 and 2025 TVs those icons may not load in the app, and apps it has no logo for show their name instead: the command below builds the TV's own icons into the app.

Older LG TVs (webOS 3) don't let Free My TV see their apps at all, so the shelf stays empty. There your computer asks the TV instead (the TV asks once whether to allow it), and the list and icons are built into the app. Run it again after installing new apps on the TV:
```bash
python3 webos/apps.py 192.168.1.50 && python3 webos/build.py && python3 webos/install.py 192.168.1.50
```

Developer Mode lasts about 40 days: open the Developer Mode app now and then and press **EXTEND**, or let your computer do it with `python3 webos/renew.py 192.168.1.50` (it needs the TV on and reachable, and the key `install.py` already saved). Run that on a schedule and you never touch EXTEND again — weekly is plenty; `webos/renew.py` shows a cron line for macOS and Linux and a Task Scheduler one for Windows. To remove Free My TV, run `python3 webos/install.py 192.168.1.50 --uninstall`.

## Samsung TVs (Tizen)

The same home screen as a Samsung app, with everything the LG one has: the picks, the shelf, the drawer with the inputs, the weather and the prices, day and night, and its own settings. It installs through Samsung's own Developer Mode, with nothing rooted or changed on the TV, and Samsung's home screen stays where it is.

You need a Samsung TV on Tizen, from 2015 or newer, and a computer on the same Wi-Fi (a 2015 UE48JU6100 on Tizen 2.3 was reported working, #317, while a 2016 Full HD UE49K5670 refuses developer installs altogether, with `failed[118]` even from Samsung's own `tizen install`, #349 (but this is fixable — see [tizen/install-118.md](tizen/install-118.md)): on a 2016 UE49KU6640 and a UN49KU6400 the same answer was a copy left by an earlier failed install, which `python3 tizen/install.py <IP> --uninstall` removed (sign with a Tizen certificate there: a Samsung one kept getting it on the KU6400); Orsay models can't run it, but a Google TV streamer on HDMI can). 2015 and 2016 TVs can't run TizenBrew, so on those build it yourself (below); TV Settings isn't in the drawer there, since apps can't open the TV's settings, nor on 2017 and 2018 TVs (Tizen 3 and 4), which freeze trying (#257); the remote's own Settings button works on all of them.

1. **On the TV**, open **Apps** and type `1 2 3 4 5` on the remote. Turn **Developer mode** on, type your computer's IP address in **Host PC IP**, and restart the TV.
2. **On your computer**, download [TizenBrew Installer](https://github.com/reisxd/TizenBrewInstaller/releases/latest), the community's installer for Samsung TVs, open it and connect to your TV.
3. **Install from GitHub:** type `simbasjungles/free-my-tv`. On 2023 and newer TVs it asks you to sign in to your Samsung account once, to sign the app for your TV.
4. **Straight to it:** in the TV's settings, under Start Screen Options, turn on **Autorun Last App**: the TV turns on into Free My TV (tested on a 2017 TV; TVs from 2018 to 2021 were reported not to reopen it, #356). There, move Free My TV to the first place in the Home bar, so it's one press away.

TizenBrew Installer said *Package installed*, but Free My TV isn't on the TV? It can say that when the TV refused the app (#490); `python3 tizen/install.py <TV IP>`, with the release's `FreeMyTV-tizen.wgt` in this repository's folder, shows the TV's own answer. `download failed[116]` there means the TV has too little free storage left for apps: delete some you don't use (on 2020 and newer TVs, *Settings* → *Support* → *Device Care* → *Manage Storage*; about 70 MB free was enough on a 2020 TU7020), restart the TV, then install again.

This build takes your city from the TV's time zone (change it in *Home Settings* → *City*), and for the trending picks you type your [TMDB key](#the-tmdb-key) in *Home Settings* → *TMDB key*. To build it with your own `config.properties` instead, open the folder in Claude Code and say *"Install Free My TV on my Samsung TV at 192.168.1.50. I live in Lisbon."* It sets up Samsung's tools, and on 2023 and newer TVs you sign in to your Samsung account in the browser to make the certificate. Your signed build installs with `python3 tizen/install.py 192.168.1.50`, which needs only Python: no Tizen Studio, and no Rosetta on Apple Silicon Macs.

`install failed[118]` from a build of your own on a 2017 or older TV? Samsung's current certificate tool (`certificate-generator` 0.1.5) signs under a new root, *Tizen Developers Root Class*, and a 2017 UE49MU6179 (Tizen 3.0) refused every build signed that way while taking the same build with a certificate from version 0.1.4 (#597); `tizen/install.py` says so when it sees that root. Version 0.1.4 is still in Samsung's repository (`download.tizen.org/sdk/tizenstudio/official/binary/certificate-generator_0.1.4_<os>-64.zip`): put its `data/tools/certificate-generator` in place of the one in `~/tizen-studio/tools` before `tizen certificate`. Its certificates end on 2027-01-01, as the old root does.

## Settings

The first values come from `config.properties`, created by the first build (Google TV, LG and Samsung use the same file). Most of them can also be changed on the TV, in *Free My TV* → *Home Settings*, and the TV's choice wins:

| Key | What it does | Default |
|---|---|---|
| `tmdb_key` | Your free TMDB key, for the picks | empty |
| `tmdb_region` | Your country (two letters): which titles are on which app | `US` |
| `watchmode_key` | Optional, free [Watchmode](https://api.watchmode.com/) key: a pick opens the title's page in its app. On Google TV and Android TV you can also send it from your phone, and on LG and Samsung type it in *Home Settings* → *Watchmode key*. On Samsung, Prime Video only; on LG, Prime Video and Apple TV | empty |
| `rpdb_key` | Optional: a key of your own [RPDB](https://ratingposterdb.com/) plan. On LG and Samsung, *Home Settings* → *Posters with ratings* puts the picks' IMDb, Metacritic and Rotten Tomatoes scores in a strip along their posters' bottom: *Off* (the default), one of RPDB's four free styles (no key needed) or *Custom*, whose key is typed on the TV below it; this one is *Custom*'s until one is typed, and with it the row starts on *Custom* instead of *Off*. A poster RPDB doesn't have stays TMDB's | empty |
| `plex_url` and `plex_token` | Optional, your Plex server's `plex.direct` address and token: its newest titles join the picks and open on their page. Google TV only | empty |
| `trakt_client_id` | Optional: the Client ID of your own free [Trakt](https://trakt.tv/oauth/applications) API app. Home Settings > Picks then gets a Trakt row to sign in with a code, and the picks start with what you're in the middle of, bring in your watchlist and leave out what you've watched. On LG and Samsung the row is in Home Settings (*Trakt*; tried on one 2023 Tizen 9 Samsung so far, no LG yet) | empty |
| `home_assistant_url`, `home_assistant_entities` | Optional: buttons for your own [Home Assistant](#home-assistant-buttons-optional) in the bottom drawer (Google TV only; the token goes from the computer, not in here) | empty |
| `latitude`, `longitude` | Your city, for the weather and the sunset | New York |
| `city` | The name on the weather card | `Weather` |
| `hide_animation` | Leave cartoons and anime out of the picks; *Cartoons and anime* in Home Settings (under *Picks* on Google TV) changes it on the TV | `false` |
| `kids_picks` | `true` keeps only the picks that TMDB lists as rated L or 10 in Brazil (whatever your `tmdb_region`; a title with no Brazilian rating there is left out), and leaves out horror, thriller and crime, on the home screen and the screensaver. Only the picks: the apps open as always. Not in Home Settings, so it can't be turned off on the TV. LG and Samsung only | `false` |
| `open_in_stremio` | A pick opens on its page in [Stremio](https://www.stremio.com/) when the Stremio app is on the TV, instead of in the app it streams on. The picks stay the same: only from the TV's own apps. Google TV only | `false` |
| `open_in_nuvio` | The same, in [Nuvio](https://nuvio.tv/) (`com.nuvio.tv`, or `com.nuvio.app` from Google Play). With both apps on the TV and both lines `true`, Nuvio opens. Google TV only | `false` |
| `open_in_lampa` | The same, in [Lampa](https://github.com/lampa-app/LAMPA) (`top.rootu.lampa`), which takes the title's themoviedb.org address and shows its own card for it (Free My TV fetches nothing new). With more than one of the three on the TV and their lines `true`, Nuvio opens, else Lampa, else Stremio. Google TV only | `false` |
| `language` | `auto` (follows the TV), or a language with a [translation](#translations) (`en`, `pt`, `es`, `de`, `ru`, `fr`, `ja`…) | `auto` |
| `show_crypto` | Show Binance crypto prices on home and screensaver | `true` |
| `currency` | Crypto prices in `USD`, `EUR`, `BRL`…; on Google TV and Android TV, each coin's row in *Home Settings* can also be *On, in dollars*, to show that coin in dollars while the rest stay in your currency | `USD` |
| `temperature` | `C`, `F` or `auto` | `auto` |
| `theme` | `auto` (dark from sunset to sunrise), `light`, `dark` or `schedule` (dark between two times set on the TV, 19:00 to 6:30 until you change them) | `auto` |
| `disable_assistant` | Also turn off Google Assistant | `false` |
| `screensaver` | `false` keeps the TV's own screensaver: Free My TV then changes only the home screen and the promo apps (Google TV) | `true` |
| `hide_services` | Streaming services to leave out of the picks even when their app is on the TV (`netflix`, `prime`, `disney`…), comma separated; for apps the TV ships that you don't subscribe to. On Google TV and Android TV, a service that TMDB lists in your country under the same name as an app on the TV also appears in *Picks from*, off until you switch it on. It is where the switches in Home Settings › Picks › Picks from start (Home Settings › Picks from on LG and Samsung); what you switch on the TV wins | empty |
| `hide_apps` | Apps to leave out of the shelf, All Apps and the picks, by id or name (part of it), comma separated; for apps the TV ships that can't be uninstalled, like Samsung's built-in Netflix. LG and Samsung only | empty |
| `shelf_apps` | The shelf's apps in this order, by id or name (part of it), comma separated; changing it wins once over the shelf picked on the TV. On Samsung, a whole app id also brings an app the TV leaves out of its list, like one installed in Developer Mode. LG and Samsung only | empty |
| `drawer_first` | `true` opens the home screen with the drawer already out (apps in the middle, inputs, weather and prices below), so nothing has to be scrolled to reach the inputs; Back closes it to the full page. For a TV whose streaming apps live on a box, where the picks stay empty. LG and Samsung only | `false` |
| `samsung_home_button` | `true` brings Free My TV back when you press Home in an app you opened from it: Smart Hub shows for a moment, then Free My TV (Home in Free My TV itself still opens Smart Hub). Free My TV then keeps running behind that app and asks the TV, about once a second and only on the TV itself, whether it still shows and whether Smart Hub came up; anything else that takes the screen from it (another input, an app opened by voice or from your phone) brings Free My TV back too. *Home Settings* → *Home button* turns it off on the TV. Your own Samsung build only, Tizen 3 and newer (tried on a 2023 TV and two 2024 ones, and on a 2018 Tizen 4 one leaving YouTube with Back; installed on a 2020 Tizen 5.5 one, where it kept running in the background through standby instead of loading again): it changes the app's manifest, so the release doesn't carry it yet | `false` |
| `samsung_hbbtv` | `true` opens the apps that are only a doorway to a broadcaster's HbbTV service (BBC iPlayer, Channel 4, SVT Play), which from Free My TV show a loading wheel or land on Smart Hub, in the TV's own HbbTV viewer, as Samsung's home screen does. Your own Samsung build only (tried on one 2025 S95F, Tizen 9): it adds a privilege to the app's manifest, so the release doesn't carry it yet | `false` |
| `samsung_hub_shortcut` | `true` adds a **Smart Hub** button at the end of the drawer's shortcuts: it opens Samsung's own home screen. For TVs where another tool (Vetro, for one) made Free My TV the Home app: there the Home key opens Free My TV, and Smart Hub is otherwise out of reach from the remote. On any other Samsung the Home key already does this, so leave it off. Your own Samsung build only (the same button was tried on one 2023 CU7000, Tizen 9; a TV that has no such app says it couldn't open it) | `false` |
| `immich_server` | Optional: your [Immich](https://immich.app) server: [your own photos](#from-an-immich-server) come from it, on each TV you send its key to (with `tools/send_key.py`, never here). Google TV only | empty |
| `open_picks_in` | Where a pick opens: `apps` (the streaming app that has it), `nuvio` (its page in Nuvio, when the TV has it) or `litefin` (its page on your Jellyfin server in [Litefin](https://github.com/MoazSalem/litefin), or Seerr's page when the server doesn't have it); Home Settings changes it on the TV. LG only (Samsung passes no link yet) | `apps` |
| `jellyfin_server` | With picks opening in Litefin, your Jellyfin server's address (`http://192.168.1.20:8096`; plain `http` only on your home network). Signed in with a Quick Connect code (Home Settings › Jellyfin), the picks are only titles the server has: what you stopped partway and the next episode of what you're watching first (they play in Litefin), then what's trending among them, then its newest, each opening on its own page in Litefin. Home Settings changes the address on the TV. LG only | empty |
| `cec_wake` | Optional, for a box behind a soundbar on an Amlogic TV or projector (one whose `/dev/cec` the shell can write; tried on one Wanbo T6 Max): its HDMI-CEC address, `1.1.0.0` for the soundbar's first input. The TV's input switch selects only the soundbar's port, so a sleeping box stayed off: in Free My TV mode, Free My TV wakes it when it opens an HDMI input and, with *At power-on* → *Live TV*, as soon as the TV starts, opening the input when the box answers (a "Turning on…" screen meanwhile; any key stays on the home screen). Google TV and Android TV only | empty |
| `cec_unmute` | Optional, for the same TVs when they mute the soundbar as they start: `true` makes Free My TV unmute it over HDMI-CEC (Volume Up, then Volume Down if that raised it) when it opens an HDMI input, and for a minute after, each time the TV mutes it. A soundbar you muted yourself is unmuted too when you open an input. Google TV and Android TV only | `false` |

Changed something? Run `./build.sh` and install again. Keep `freemytv.keystore`: updates are signed with it.

### The TMDB key

Free, and it takes two minutes: create an account at [themoviedb.org](https://www.themoviedb.org/signup), then open [Settings → API](https://www.themoviedb.org/settings/api) and request a developer key. Paste the *API Read Access Token* (or the *API Key*) after `tmdb_key=`. It's your key: `config.properties` stays out of git.

On Google TV and Android TV you can also add it on the TV, which the APK from the releases needs: *Home Settings* → *TMDB key*
shows a QR code. Scan it with your phone (on the same Wi-Fi), paste the key and send it; the TV checks it with TMDB and
keeps it. The code works once, for 5 minutes, and only while it's on screen. The phone's page is plain HTTP on your own
Wi-Fi: on a network you don't trust (a hotel's), type the key instead. No phone at hand? *Type it with the remote*: the
short *API Key* (32 characters) is the easier one to type. A key added on the TV wins over the one in `config.properties`,
and *Remove the key* goes back to it.

On LG and Samsung you can also type it on the TV, in *Home Settings* → *TMDB key*: the short *API Key* (32 characters) is the easier one to type with the remote. TMDB checks it before it's saved, it stays on the TV, and it wins over the one in `config.properties` (*Remove the key* goes back to that one).

No key, and no wish to make an account? On LG and Samsung, *Home Settings* → *Picks without a key* brings picks from [TVmaze](https://www.tvmaze.com), which asks for neither: the most popular shows with new episodes this week on the TV's streaming apps. It's off until you turn it on, since it's one more service the TV talks to. Shows only (TVmaze has no movies), with their titles in English, and TVmaze doesn't say which country has a show, so one may be missing from your app. With a TMDB key the picks are TMDB's again, movies included. Not on 2015 and 2016 Samsung TVs, which don't trust TVmaze's certificate.

### Opening a title, not just its app (optional)

With a free [Watchmode](https://api.watchmode.com/) key (*Home Settings* → *Watchmode key* on Google TV and Android TV: a QR code for your phone, or typed, as for the TMDB key; or `watchmode_key=` in `config.properties`, and the TV's wins), a pick opens its own page in the streaming app instead of the app's home. The free plan (2,500 credits a month) is enough: each title costs two requests the first time and is remembered after that. It works where the app takes the title's web address (tested: Prime Video, JioHotstar, Netflix and Disney+); where it doesn't, the pick just opens the app, as without a key.

On Samsung, a Watchmode key (*Home Settings* → *Watchmode key*, typed with the remote, or `watchmode_key=` in `config.properties`; the TV's wins) opens Prime Video's picks on their title (tested on a 2023 Tizen 9 TV). Disney+, Netflix and HBO Max open at home there whatever they're sent, so they aren't looked up, and a title is looked up only when you open it: nothing is spent on picks you don't watch.

On LG, the same key opens Prime Video's and Apple TV's picks on their title (reported on a 2021 webOS 6 TV; a series opens on the show's page). Disney+ opens at home there too, and the other apps open as before.

### Home Assistant buttons (optional)

On Google TV and Android TV, the bottom drawer can hold buttons for your own [Home Assistant](https://www.home-assistant.io/): a light, a scene for movie night, a fan. In `config.properties`:

```properties
home_assistant_url=http://homeassistant.local:8123
home_assistant_entities=light.living_room, scene.movie_night, switch.fan
```

Build and install again: *Home Settings* gets a *Home Assistant* row (only builds with an address have it). Then send the token from the computer, a long-lived access token (in Home Assistant: your profile → Security → Long-lived access tokens):

```bash
python3 tools/send_key.py 192.168.1.50 home_assistant_token
```

It asks for the token without showing it, checks it with your server, lists what each entity becomes, sends it over adb into the app's private files, and asks the TV whether it arrived (Android 9 and newer). It never goes into the APK or `config.properties`, since any app on the TV can read an installed APK, and a Home Assistant token reaches every service, locks included. A Home Assistant user of its own that isn't an administrator is still safest. `--remove` takes it off the TV again.

Then turn on *Home Settings* → *Home Assistant* on the TV: it starts off. A group of buttons joins Inputs and Shortcuts, one per entity (up to 8, in your order), with its name from Home Assistant; every tile in the drawer shares one width, so more buttons make them all narrower. OK toggles a light, switch, fan or cover, turns on a scene or script, runs an automation or presses a button; one that is off shows dimmed. Locks and alarms are never offered, since anyone in the room can press a TV remote, and covers only when they shade a window (awning, blind, curtain, shade or shutter): not garage doors, gates or doors, nor a cover without a class, as many garage doors are. A script, scene, automation or button runs whatever it's set to do, so don't list one that unlocks a door, opens the garage or turns off an alarm: the same promise as no locks. The address can be `http://` only on your own network (a private address like `192.168.1.20`, or a `.local`, `.lan` or `.home.arpa` name); anything else needs `https://`, and redirects aren't followed.

### Your own photos (optional)

On Google TV and Android TV, from your phone: *Home Settings* → *My Photos* → OK → *Import photos*. After OK, the TV shows a QR code; scan it with your phone's camera, choose the photos and send them. The phone has to be on the TV's Wi-Fi: the code opens a small page on the TV itself (plain HTTP on the TV's address on your home network, with a random address that only that code carries), nothing goes through the internet, and the page closes when you leave that screen, or after 30 minutes. The phone makes each photo smaller first (2400 pixels at most on its long side, as JPEG, upright, without its location and other tags) and sends them one at a time; a tick shows on each one that arrived.

Or, with the TV connected over adb (see *Install*), send photos or whole folders from your computer:

```bash
python3 tools/photos.py <TV IP> beach.jpg hills.jpg Holidays/
```

They land in the app's own folder on the TV (no permission needed); on Android 11, which keeps adb out of other apps' folders, they go through Free My TV itself. The next time the home screen, the screensaver or Free My TV's settings open, the app imports each one: turned upright, kept whole (never cropped) at the TV's size and saved without its GPS and other tags; what was sent is then deleted. The screensaver shows them in the order you sent them, instead of the picks' photos: most fill the screen with a slow zoom, as the picks' do (a 3:2 or 4:3 photo loses a little of its height), and those that would lose more than about 30% of their height or width, like portraits and panoramas, show whole and still, on black; without a TMDB key, or with *Top of the screen* on *Clock*, one of them is the home screen's background, a new one every hour (behind the picks and Continue Watching the home screen never shows them). *Home Settings* → *My Photos*: the arrows turn them on or off, and OK opens them all in a grid (with an Immich server set up, OK chooses where they come from instead). There, OK on a photo leaves it out of the screensaver or puts it back, makes it the home screen's background (instead of a new one every hour), moves it in the order, shows it whole or removes it; the row above sets how long each one shows (30 seconds to 30 minutes), in order or shuffled, the home screen's background (every hour, the one you picked, or none) and *Remove all*, which also puts these choices back to how they started. Up to 100; JPEG, PNG and WebP, and HEIC on Android 9 and newer.

#### From an Immich server

With an [Immich](https://immich.app) server, the TV can fetch them by itself. In `config.properties`, set `immich_server` to its address (`http://192.168.1.20:2283` on your network, or its `https://` address), then build and install again. Then make a key in Immich → *Account Settings* → *API Keys* (`asset.read`, `asset.view`, `asset.download` and `album.read` are enough) and send it to each TV that should show your photos (Android 9 and newer):

```bash
python3 tools/send_key.py <TV IP> immich_api_key
```

It asks for the key without showing it, checks it with your server (a search, a preview and an original, as the TV does), puts it in the app's private storage on the TV over adb, and asks the TV whether it arrived. It never goes into the APK, which any app on the TV can read, nor into `config.properties`; `--remove` takes it off the TV. A TV without the key keeps *My Photos* as above.

Every 6 hours, when the home screen opens, a new random choice of up to 40 photos comes in (at least 1080 pixels on their short side), one at a time, through the same import. Nothing goes before something new has come: at 100 the oldest of Immich's make room, and the photos you sent with `tools/photos.py` always stay. *Home Settings* → *My Photos* then chooses where they come from: *Default* (none of yours: the picks' photos), *Immich: all photos* or one of its albums; after a change, the previous ones go as the new ones arrive. TVs with little memory or a 720p screen take Immich's preview of each photo instead of the original.

A server given as `http://` must be on your own network (a private address like `192.168.1.20`, or a `.local`, `.lan` or `.home.arpa` name; the build stops otherwise), and only its address may be reached without HTTPS; anything else needs `https://` (over Tailscale, the server's `https://<machine>.<tailnet>.ts.net` address, which Tailscale can serve with a certificate). The app never follows a redirect from it, so the key only goes to that address.

### Your Plex library (optional)

Set `plex_url` and `plex_token` in `config.properties`, and one of the newest movies and one of the newest shows of your Plex server (another one each time the list is made, a few times a day, among the latest 8 of each kind) join the picks, with their own poster and backdrop, tagged "Plex". A tab shows at most one. Selecting one opens the title's page in the Plex app. If the server can't be reached when the list is made, its titles are left out.

This is for Google TV and Android TV, and it needs the TMDB key and at least one streaming app on the TV: without those no picks come at all, Plex included.

- **`plex_url`** is the server's own `plex.direct` address, which has a valid certificate (the TV checks it as for any site; plain `http` and any other address are ignored, so a typo never sends your token anywhere). It looks like `https://192-168-1-20.0123456789abcdef0123456789abcdef.plex.direct:32400`: your server's local IP with dashes, then its id. Open any item in Plex's web app, *Get Info → View XML*, and the address bar has it, before `/library/...`.
- **`plex_token`** is on the same address, after `X-Plex-Token=`. It gives access to your Plex account, and any app on the TV can read the APK it is built into, so use the token of a Plex Home *managed user* with access to your libraries, not your own, and never commit it.

The TV talks to your server directly on your network. If the server can't be reached, the other picks load as usual.

## Going back

On the TV: *Free My TV* → *Home Screen* → *Original*. The factory home screen, screensaver and every app come back exactly as they were. If the new home screen ever crashes three times in five minutes, it switches back by itself.

To remove it for good, switch to *Original* first, then uninstall *Free My TV* (Settings → Apps). Uninstalled it while it was on? Install it again and pick *Original*: the list of what it turned off is kept in the TV's settings, so everything comes back.

If neither Home nor *Free My TV* opens any more (something turned the app off, say), a computer brings the TV's own home screen back. The first command lists what is off; turn on the ones it shows, the setup app (`setupwraith`) last:
```bash
adb shell pm list packages -d
adb shell pm enable com.google.android.apps.tv.launcherx
adb shell pm enable com.google.android.tvlauncher
adb shell pm enable com.google.android.tungsten.setupwraith
adb shell pm enable io.freemytv
```

## What it changes

- It becomes the home screen and, unless `screensaver=false`, the screensaver.
- Picking Continue Watching in Home Settings grants `READ_TV_LISTINGS` with `pm grant` through the TV's own ADB; *Original* takes it back with `pm revoke`, and the switch back to Free My TV mode grants it again while Continue Watching is still picked. Pictures come from the TV (`content://`, `android.resource://`) and from the picture addresses the apps themselves left there (Netflix, for one): `https` only, never an address on your home network, pictures only, with a size and a time limit. Plex's, once you sign in to Plex on the TV, come from your Plex server and Plex's own artwork.
- It turns off, without uninstalling:
  - the stock home screen and screensaver (the screensaver stays with `screensaver=false`);
  - Google TV's recovery home, Play Games and YouTube Music;
  - on TCL TVs, messages, store demo, hotel menu, manuals, mirroring and logging apps;
  - on Philco TVs, AI PONT (promo channels and app downloads) and the manual;
  - on Multilaser TVs, Anoki's screen-content recognition (ACR) and the manual;
  - on KTC-made TVs (NextStar), Anoki's screen-content recognition (ACR), the store demo and the manual;
  - Google Assistant, only with `disable_assistant=true`.
- On Google TV, the Assistant's results for films and shows come from Google TV's home app, which is off in Free My TV mode: asking it to play a show can end in "Sorry, I don't understand", and a search can show only YouTube videos. Opening apps, questions and apps' own voice search (YouTube's, for one) still work; *Original* brings it all back.
- On Chromecast with Google TV, phones and Chrome can't cast to it in Free My TV mode: its Cast receiver gets the device certificate that senders check from Google TV's setup app, which Free My TV mode turns off (with the stock home screen off, that app's recovery screen would take the Home button), and reads it only when it starts. Casting comes back with *Original* and a restart. Other Google TV devices may do the same.
- On TCL TVs, the remote's Netflix, YouTube and Prime buttons keep working through a small accessibility service that only reads those buttons. Pick what each one opens in *Free My TV* → *Remote Buttons*; *Original* turns the service off. The Settings button opens TV Settings; in *Remote Buttons* it can open *Quick Settings* instead, a panel over what's playing (Inputs, Display, Sound, Network, Bluetooth, Accessibility and all settings) in place of Google TV's, which is part of its home screen. The TV button of TCL's newer Bluetooth remotes (C7L, C805) opens TCL's program guide on the antenna, as it does in *Original*. On TCL TVs with Android 11 the service stays off, since with it the TV moved the volume two steps per press: there the buttons work on Free My TV's home screen. On TCL's Google TV 14, where a held Volume key moved a single step with the service on, a small loop in the TV's own ADB shell watches the remote's keys for a held Volume key and repeats it; it keeps nothing, and *Original* stops it. On Vestel-made TVs (F&U and other store brands) the same goes for the Netflix, YouTube, Prime Video and Google Play buttons (YouTube, Prime Video and Google Play keep Vestel's default until you pick an app), on Xiaomi (Formovie) projectors for the Netflix button, and on KTC-made TVs (NextStar) for the Tabii button. On Sony TVs, the BRAVIA CORE, Netflix, Disney+, Prime Video, YouTube and Crunchyroll buttons (and Google Play or SonyLIV, on remotes that have them) can each open the app you pick, or keep Sony's default. On Sony's Google TV models, where those buttons went through Google TV's home screen, they open their own apps unless you pick otherwise. There the gear (Settings) button, which opened Google TV's panel, opens TV Settings. On Xiaomi TVs whose remote has a Mi button instead of Home, that button opens Free My TV instead of PatchWall (or, if you pick it, PatchWall as before, or another app). On Xiaomi TVs, the YouTube button opens YouTube again (Google TV's home screen answered it), and the PatchWall button can open the app you pick. On Xiaomi's MiTV-AFKR0, the buttons marked Mi TV+, Netflix, Prime Video and YouTube can each open the app you pick (Mi TV+ keeps PatchWall until you do). On Xiaomi TVs sold in Russia, the same goes for the Okko, VK, Rutube, KION, Wink and IVI buttons, which keep Xiaomi's default until you pick another app. On Hisense TVs, the Prime Video, YouTube, Disney+, All Apps, Settings and profile buttons, which Google TV's home screen answered, open what you pick (All Apps opens Free My TV's own; Netflix stays with the TV). The Input button, which only Google TV's home screen answered there, opens Free My TV's inputs. On Chromecast with Google TV, the YouTube button opens YouTube again (Google TV's home screen answered it), or the app you pick; Netflix stays with Google. On the Google TV Streamer, the YouTube, Netflix and ★ buttons can each open the app you pick or Free My TV's All Apps: YouTube opens YouTube (Google TV's home screen answered it, and ★ too), and Netflix and ★ keep Google's default until you pick something, so ★ does nothing in Free My TV mode until then. On onn streamers, the YouTube, Netflix, Disney+, Paramount+ and Free TV buttons can each open the app you pick, Free My TV or its All Apps: YouTube opens YouTube (Google TV's home screen answered it, and Free TV too), and the others keep onn's default until you pick something, so Free TV does nothing in Free My TV mode until then. On the JVC G24 (Skyworth), whose Inputs and Settings buttons need Google TV's home screen, Inputs opens the TV's list of inputs and Settings a small Quick Settings panel (Picture, Sound, Inputs, Wi-Fi, Bluetooth and TV Settings). On Philips' Google TV models, the Settings and apps buttons, which Google TV's home screen answered, open TV Settings (or *Quick Settings*) and Free My TV's All Apps, the Menu button opens TV Settings from Free My TV's home screen, and the Netflix, YouTube, Prime Video and TV Guide buttons keep Philips' default until you pick an app. On Haier's Google TV models, the Settings (gear) button, which opened Google TV's panel, opens *Quick Settings* over what's playing, on an HDMI input too, so the picture settings (color temperature and the rest, in *Display*) are one press away; in *Remote Buttons* it can open TV Settings instead. Any of these buttons can also be set to *Sleep Timer*: each press moves the sleep timer to its next time (5, 10, 15, 30, 60 and 90 minutes), and the press after the last turns it off. On any of these TVs, setting every button to *Nothing* (or the brand's default) turns the service off (on Hisense it stays on for the Input button).
- With *Home Settings* → *Now Playing widget* on (it starts off), what an app is playing shows in place of the prices while it plays, on the home screen and the screensaver. Android hands that only to a notification listener, so turning the widget on allows ours through the TV's ADB; turning it off, *Original* and the switch back after crashes take it away. Where the TV refuses it, the row says so.
- On HY300 projectors, whose stock home screen was the only way to them, the bottom drawer gets *Keystone* (keystone, zoom and projection mode) and *Screen Mirroring* (the projector's Miracast receiver), and HDMI opens through the projector's own player.
- On XGIMI projectors, the remote's focus button turns Google TV's home screen back on; Free My TV turns it off again a few seconds later, so Home keeps opening Free My TV. Focus itself is left to the projector.
- Where *TV Settings* opens the TV maker's own menu instead of Android's (older Philips TVs, whose menu has no Apps), the bottom drawer gets *App Settings*: Android's list of apps, to force-stop one, clear its data or uninstall it.
- *Home Settings* → *Recent Apps* (off by default, Google TV and Android TV) puts *Recent Apps* in the bottom drawer, and on the remote's app-switch key where it has one; *Drawer and Home twice* also opens it with two quick presses of Home (not on Xiaomi TVs, whose remote sends one press as several), and *Top Buttons* can add it as a round button. It shows the open apps over the blurred home screen: OK opens one, ▲ closes it. Closing stops the app (`am force-stop`), so it starts from scratch next time; the TV's own pieces, what its inputs and remote need, apps whose accessibility service is on, and the keyboard can't be closed. It reads the list only while it's open, with `dumpsys activity recents` and `ps -A` through the TV's ADB.
- *Home Settings* → *Folders in All Apps* (off by default, Google TV and Android TV) groups the apps in *All Apps*. With it on, holding OK on an app there opens a menu: *Put on the shelf* (or *Take off the shelf*), *New folder…*, *Move to* a folder you made, and *Take out of the folder*. OK opens a folder, Back leaves it, and holding OK on a folder renames or deletes it (its apps go back to the list). Folders live only in All Apps: the shelf and the picks don't change, and nothing is uninstalled. With it off, holding OK on an app in All Apps puts it on the shelf or takes it off right away, as before (with *App options* on, it opens the menu with them), and the folders you made are kept for when you turn it on again.
- On Google TV, Android TV and Fire TV, hold OK on a top button or shelf app to move it directly on Home: ◀ ▶ changes its position, OK saves, and Back cancels. Leaving Home also cancels an unfinished move. A short press still opens the item; the Shelf and Top Buttons editors in Settings remain available.
- *Home Settings* → *Thick focus frame* (off by default; Google TV, Android TV, Fire TV, LG and Samsung) puts a white, black-edged frame around the focused app, on the shelf and in *All Apps*, for anyone who finds it hard to see which one is picked.
- *Home Settings* → *App options* (off by default, Google TV and Android TV): holding OK on an app opens a menu with *Force stop*, *Clear cache*, *Clear data…* and *Uninstall…*, either *In All Apps* or *In All Apps and on the shelf*. The first three need Free My TV mode. *Clear data…* and *Uninstall…* are only offered for apps you installed and ask first: clearing signs you out of the app and deletes its settings and downloads, and Android's own screen confirms an uninstall. Apps the TV needs (its own system pieces, the keyboard, an accessibility service, what the inputs use) are never stopped or cleared, and an app that saved the TV's Wi-Fi network keeps its data. On the shelf the menu also has *Move* and *Take off the shelf*; with the shelf left out, holding OK there moves the app as before.
- *Free My TV* → *Top Buttons* → *App Store* (Google TV, Android TV and Fire TV) adds a shopping-bag shortcut to the top of the home screen. It opens Google Play or, on Fire TV, Amazon Appstore; on a TV with neither, Yandex TV's own store or RuStore. OK adds or removes it; ◀ ▶ moves it next to Live TV or wherever you prefer. It starts off, and is unavailable when none of these stores can be opened.
- *Free My TV* → *Top Buttons* → *Bluetooth* (Google TV, Android TV and Fire TV) adds a shortcut to the TV's own Bluetooth screen, where headphones and speakers are paired and connected, to the top of the home screen. It starts off and changes nothing on the TV by itself. Where the TV has no such screen to open (Android TV 9's *Remotes & accessories* can't be opened by another app), on Android 8 to 11 it opens Free My TV's own list of the headphones and speakers paired with the TV instead: OK connects one (*Connecting…*, then *Connected*) and makes it the TV's sound, so a set used with a phone meanwhile no longer has to be paired again; OK on the one connected lets it go, and *Pair a new device* opens the TV's pairing screen. Nothing is paired, unpaired or changed in settings. From Android 12 on, a TV with no such screen has no button.
- *Home Settings* → *At power-on* (Google TV and Android TV, where the TV has live TV or an HDMI input) decides what shows after the TV starts from off; waking from standby is left alone. Some TVs (TCL's Google TVs among them) start in standby after a power cut: there it acts when the screen first comes on. *TV's choice* (the default) changes nothing. *Home screen* gives the screen back to Free My TV when the TV's live TV app puts itself on top during the start, as some MediaTek TVs do, but only if no key has been pressed since the home screen came up. *Live TV* opens what the Live TV button opens (live TV, or the HDMI input picked in *Live TV button*, and then the row shows that input's name) about 10 seconds after the home screen comes up, unless a key was pressed first (on Sony, Sony's TV app, which remembers the last input and channel). Any HDMI input can also be picked right there (*HDMI 1*, *HDMI 2*…), for a projector or a TV with one box on it: it opens the same way, and the Live TV button stays as it is.
- On the Hisense L9Q projector (`hengshan`), Free My TV keeps the screen awake while Android apps play media audio, including music in the background. Pausing or stopping playback lets the usual screensaver and sleep timers take over. You can still turn the projector off with the remote.
- *Free My TV* → *Sleep Timer* turns the TV off after 5 minutes to 4 hours, with the minutes left over any app (top center, or the corner you pick). It presses the remote's Sleep key through the TV's own ADB, so it works in Free My TV mode; *Original* stops it.
- Picture, sound, inputs, remote pairing, Google services and the Play Store are on a protected list, checked before every change, and so are Android's own pieces and factory menus. Before anything goes off, the TV is asked whether its inputs or its remote's Input key depend on it; those stay on.
- On Google TV, the setup app goes off before the stock home screen and comes back after it, so its recovery screen never takes over the Home button in between.
- Apps that saved a Wi-Fi network are never turned off, since Android would erase the network. If the TV's first setup (or its own home screen) saved yours, the switch asks you to forget the network and connect again in Settings first (saved networks out of range don't show there; Claude Code can remove them).

## Any TV

Free My TV runs on Google TV and Android TV: TCL, Sony, Hisense, Philips, Xiaomi, Vestel-made TVs (F&U), KTC-made TVs (NextStar) and more, plus streamers like Chromecast with Google TV, the Google TV Streamer, onn 4K, the Xiaomi Mi TV Stick and NVIDIA Shield, and projectors like the Wanbo T2 Ultra. And on [LG](#lg-tvs-webos) and [Samsung](#samsung-tvs-tizen) TVs, as an app.

**Huawei TVs (HarmonyOS), the Kalley 43G200 and some CVTE-made TVs:** there Free My TV stays an app you open. After the switch, one of each didn't start again (the Huawei came back only with a factory reset), so the switch refuses on them, and one already switched by an older version goes back to *Original* by itself. The CVTE ones are sold under many names (an HQ Screen HQS32NKHM was the one that stopped at its logo): they are the TVs where `adb shell getprop ro.CVT_EN_COMMON_HOME_INTENT` answers `1`, which only start with their own home screen on.

**Fire TV:** Amazon's home screen keeps the Home button, so there *Free My TV* mode turns nothing off: its accessibility service brings Free My TV back each time Home opens Amazon's home screen. Turn it on once in the TV's *Settings* → *Accessibility* → *Free My TV* (the *Home Screen* choice reminds you while it's off; there it also sees which app is in front, nothing on the screen). *Original* gives the Home button back to Amazon. The screensaver stays Amazon's, and the options that go through the TV's ADB (Sleep Timer, the Now Playing widget) stay unavailable where a Fire TV's ADB doesn't answer the app.

**A TV whose firmware runs no screensavers (some CVTE TVs, for one):** Android starts a screensaver only where the firmware allows them, and some firmware turns them off for every app (`adb shell dumpsys power` says `mDreamsSupportedConfig=false` there). Free My TV's never starts on such a TV, so the switch works as everywhere, but *Home Settings* shows the screensaver as *Unavailable*, with the reason, and the texts don't promise it. Free My TV doesn't change a TV's firmware. What one owner changed by hand on a debuggable CVTE set to get the screensaver there, at their own risk, is written up in issue #588.

**Any other TV:** plug a Google TV streamer into HDMI and free that one. Same steps, same home screen.

**A different brand or model:** ask Claude. Free My TV is made to be adapted by AI. Open the folder in Claude Code and say *"set it up for my Sony"*: it reads your TV, finds its home screen and its promo apps, updates the lists below and walks you through a test. [CLAUDE.md](CLAUDE.md) tells it how.

| What | Where |
|---|---|
| Apps to turn off | `DEBLOAT` in [`HomeMode.java`](app/src/io/freemytv/HomeMode.java) |
| Apps never to touch | `PROTECTED` in the same file |
| Apps on the shelf | `SHELF` in [`HomeApps.java`](app/src/io/freemytv/HomeApps.java) |
| Your brand's live TV app | `LIVE_TV_APPS` in the same file |

## Make it yours

It's your code, and Claude Code finds its way around it. Try:

- *"Add Crunchyroll to the shelf."*
- *"Show the prices in euros."*
- *"Add Catalan."*
- *"Switch to the night look an hour after sunset."*

## How it works

- **A plain Android app, no Gradle, no libraries.** [`build.sh`](build.sh) runs aapt2 → javac → d8 → zipalign → apksigner and makes a 2 MB APK.
- **It uses the TV's own ADB, from inside the TV.** The app connects to `127.0.0.1:5555` (or the port the TV's `service.adb.tcp.port` names) with its own key (that's the *Allow USB debugging?* prompt) and runs the same commands you would: `cmd package set-home-activity`, `settings put secure screensaver_components`, `pm disable-user`, `pm grant` / `pm revoke` for Continue Watching, and, while Recent Apps is open (it starts off), `dumpsys activity recents`, `ps -A -o NAME`, `settings get secure enabled_accessibility_services` and `default_input_method`, and `am force-stop` for an app you close. On Amlogic TVs whose live TV app puts its Signal Source picker over an HDMI input, it looks at what's in front (`dumpsys activity activities`) for 8 seconds after it opens an input and sends Back (`input keyevent 4`) to that picker; with `cec_wake` or `cec_unmute` in your own build, it reads `dumpsys hdmi_control` and writes HDMI-CEC frames to `/dev/cec`. At the switch and the boot check it asks `getprop ro.CVT_EN_COMMON_HOME_INTENT`, and where that answers `1` (CVTE boards) `cmd package query-activities` for the TV's home screens. With *Bluetooth audio* on, while the drawer is open, it runs a small part of its own APK as the shell (`app_process`, `io.freemytv.BtTool`) to list the paired speakers and connect or disconnect the one you press, since only the shell may. Nothing listens to the network.
- **Drawn by hand on one Canvas**, with Android 13 shaders for the frosted glass and the sky (plain fills on Android 8 to 12, with lighter shadows and no GPU layers on 8 to 11 for their older GPUs).
- **A safety net.** A watchdog in a separate process brings back the stock home screen after three crashes in five minutes, and a boot check keeps your choice after TV updates. It leaves a launcher or screensaver you installed and picked yourself; to give Home back to Free My TV, choose *Free My TV* again in *Home Screen*.
- **On LG and Samsung, the same design in plain HTML, CSS and JavaScript** ([`web/`](web)), written for the Chromium of older TVs, with no frameworks. [`webos/build.py`](webos/build.py) packs it with `config.properties` into an `.ipk` without LG's tools, and [`webos/install.py`](webos/install.py) installs it through Developer Mode; on LG it lists and opens apps through the TV's own service bus (Luna), as LG's launcher does. [`tizen/build.py`](tizen/build.py) packs the same app into a Samsung `.wgt`, which uses Tizen's web APIs for the apps and the inputs. To preview it on a computer: `python3 webos/build.py --preview`, then open `out/webos/index.html` (a stand-in lists sample apps).
- **Continue Watching** reads Android TV's Watch Next list (what apps share about what you're watching). Only picking it grants `READ_TV_LISTINGS` through the TV's ADB; *Original* revokes it, and the switch back to Free My TV mode grants it again while Continue Watching is still picked. Pictures load from the TV (`content://`, `android.resource://`) and from the picture addresses the apps themselves left there (Netflix, for one): `https` only, never an address on your home network, pictures only, with a size and a time limit. Signed in to Plex, its titles come from Plex itself instead (`Plex.java`): your server and plex.tv, with their pictures from your server and Plex's artwork.
- **Data** comes only from TMDB (trending titles, new releases, the most popular titles when those are few, and which app streams what in your country), Open-Meteo (forecast, sunrise and sunset), optionally Binance (24-hour prices when `show_crypto=true`), optionally Watchmode (the picks' own pages in their apps, with a `watchmode_key`), optionally RPDB (the posters with their scores, when *Posters with ratings* is on), optionally your Plex server (with a `plex_url`), optionally your Immich server (your photos, with an `immich_server` and its key), optionally Trakt (what you're watching and your watchlist, with a `trakt_client_id`, once you sign in on the TV), optionally Plex (plex.tv, discover.provider.plex.tv and your Plex server: what you're watching and your watchlist, once you sign in on the TV), on LG, optionally your Jellyfin server (which titles it has, for picks that open in Litefin, once you sign in on the TV) and, on LG and Samsung, optionally TVmaze (shows for the picks while there's no TMDB key, with *Picks without a key* on).

| File | What it is |
|---|---|
| [`HomeView.java`](app/src/io/freemytv/HomeView.java) | The home screen |
| [`HomeMode.java`](app/src/io/freemytv/HomeMode.java) | Switching between Free My TV and Original |
| [`Adb.java`](app/src/io/freemytv/Adb.java) | The TV's own ADB, from inside the TV |
| [`Recs.java`](app/src/io/freemytv/Recs.java) | The picks (TMDB) |
| [`KeyPage.java`](app/src/io/freemytv/KeyPage.java), [`Qr.java`](app/src/io/freemytv/Qr.java) | The TMDB and Watchmode keys sent from a phone, and the QR code |
| [`WatchNext.java`](app/src/io/freemytv/WatchNext.java) | Continue Watching from the TV's lists |
| [`WatchArt.java`](app/src/io/freemytv/WatchArt.java) | Continue Watching pictures, from the TV and the apps' own picture addresses ([`NetPicture.java`](app/src/io/freemytv/NetPicture.java) fetches those; Plex's from Plex, once you sign in) |
| [`Plex.java`](app/src/io/freemytv/Plex.java) | Plex, once you sign in on the TV: what's in progress on your server and your watchlist, for Continue Watching |
| [`HomeData.java`](app/src/io/freemytv/HomeData.java) | Weather and prices |
| [`HomeApps.java`](app/src/io/freemytv/HomeApps.java) | The shelf, inputs and All Apps |
| [`DreamView.java`](app/src/io/freemytv/DreamView.java) | The screensaver |
| [`SettingsActivity.java`](app/src/io/freemytv/SettingsActivity.java) | The settings screen (the app's icon) |
| [`Prefs.java`](app/src/io/freemytv/Prefs.java) | Settings changed on the TV |
| [`RemoteKeys.java`](app/src/io/freemytv/RemoteKeys.java) | The remote's app buttons (TCL, Sony, Xiaomi and others) |
| [`RecentApps.java`](app/src/io/freemytv/RecentApps.java), [`ScreenBlur.java`](app/src/io/freemytv/ScreenBlur.java) | Recent Apps, over a blurred copy of the screen |
| [`Watchdog.java`](app/src/io/freemytv/Watchdog.java) | The safety net |
| [`web/home.js`](web/home.js) | The home screen on LG TVs |
| [`web/tv.js`](web/tv.js) | The TV's apps and inputs, on LG and Samsung |
| [`webos/build.py`](webos/build.py), [`webos/install.py`](webos/install.py), [`webos/renew.py`](webos/renew.py) | The LG app package, its install, and renewing Developer Mode |
| [`tizen/build.py`](tizen/build.py) | The Samsung app package |

The website ([freemytv.io](https://freemytv.io)) is in [`docs/`](docs): plain HTML, CSS and JS on GitHub Pages.

## Translations

On Google TV, LG and Samsung, each language is one file, [`app/assets/i18n/<lang>.json`](app/assets/i18n), keyed by the
English text in the code. *Automatic* follows the TV's language and uses any language that has a file (English otherwise); *Home
Settings* → *Language* lists them all (Arabic on LG and Samsung only, for now). Today: English, Portuguese, Spanish, German, French, Italian, Dutch, Polish,
Swedish, Danish, Norwegian, Finnish, Czech, Slovak, Hungarian, Romanian, Turkish, Russian, Ukrainian, Greek, Japanese, Korean, Simplified
and Traditional Chinese, Hindi, Indonesian, Vietnamese, Thai and Arabic. Portuguese, Spanish, German, Russian, Thai and Turkish were translated by hand and are the
reference (fix them by hand); the others were machine-made, and corrections from native speakers are welcome.

- **Add a language:** `python3 tools/translate.py --new ca`, then fill `app/assets/i18n/ca.json` by hand, or with
  `ANTHROPIC_API_KEY` set, `python3 tools/translate.py --fill --lang ca` (only the strings go to the API).
- **After changing text in the code:** `python3 tools/translate.py` lists what each language lacks; `--fill` translates
  only that (the hand-translated ones, Portuguese, Spanish, German, Russian, Thai and Turkish, are left for a person
  unless `--lang` names them), `--prune` drops strings the code no longer uses.
  Run `python3 tools/translate.py --check` to validate all catalogues without writing files.
- Text built at runtime has placeholders (`"{n} min ago"`), so each language puts the words in its own order. A key
  like `"unit|Automatic"` is the same English in another place, where a language may need another word.
- Counts have plural forms: `"plural|one:{n} season|other:{n} seasons"` is translated with one form per plural
  category the language uses (Russian `"one:{n} сезон|few:{n} сезона|many:{n} сезонов|other:{n} сезона"`, Japanese
  just `"other:{n}シーズン"`), and Android's plural rules pick the one for each number.
- **Right to left:** in Arabic the LG and Samsung home screen is mirrored (the shelf, the drawer and the arrows run
  from the right) and numbers are written ٠١٢٣. The Google TV app's layout isn't mirrored yet, so it doesn't offer
  Arabic for now (a TV in Arabic stays in English there). Hebrew and Persian aren't there yet.
- **Limits:** Chinese, Japanese, Korean, Hindi and Arabic are drawn with the TV's system font (Inter has no such letters).

## Privacy


No accounts, no analytics, no tracking. The app talks to TMDB, Open-Meteo (their forecast at api.open-meteo.com, the city search at geocoding-api.open-meteo.com and, on LG and Samsung while the weather card is on, their air quality at air-quality-api.open-meteo.com, with the coordinates you set, or your time zone's main city), and Binance only when `show_crypto=true`, Watchmode only when you set a key, RPDB (api.ratingposterdb.com, asked for the posters of the picks on screen by their TMDB id) only while *Home Settings* → *Posters with ratings* isn't *Off*, your Plex server only when you set a `plex_url`, your Immich server only when you set one, your Jellyfin server (LG, with picks opening in Litefin) only when you check its address or sign in to it, with a token that stays on the TV and goes to no other host, and Trakt (api.trakt.tv) only when you set a `trakt_client_id` and sign in on the TV, and Plex (plex.tv, discover.provider.plex.tv and your Plex server) only once you sign in to Plex in *Continue Watching apps*: the token stays on the TV, in the app's private storage, and is never in the APK or the log. On LG and Samsung, with *Home Settings* → *Picks without a key* on and no TMDB key, it asks TVmaze (api.tvmaze.com, and static.tvmaze.com for the pictures) for the week's shows: the date and your country go in the request, and nothing else. With `home_assistant_url` set and *Home Settings* → *Home Assistant* on, it talks to that server, yours, and to no other: only while the bottom drawer is open, to read the states of the entities you listed and to call the one you press. Turned off, nothing is asked of it, and the names it read are forgotten. On Google TV and Android TV, the APK from the release asks GitHub (api.github.com) once a week, or when you press *Updates*, for the latest release, and when there's a newer one downloads it from github.com and GitHub's download server (release-assets.githubusercontent.com); a build you made yourself asks only when you press *Updates*. The *Now Playing widget* reads what apps are playing (title, artist, the app) through a notification listener, the only way Android shares it: Free My TV allows the listener only while the widget is on, never reads a notification with it, and asks Android to unbind it as soon as it connects, so it stays unbound. What's playing never leaves the TV. While *Home Settings* → *TMDB key* or *Watchmode key* shows its QR code (5 minutes at most), the TV answers on your home network at that code's address, for one key; the key goes only to that service, to check it. Continue Watching (Home Settings) reads what your apps note on the TV itself. Its pictures are the ones already on the TV; where an app left a picture's address instead (Netflix does), the TV fetches that picture from the app's own servers (`https` only, never an address on your home network), and nothing is sent with the request. With Plex signed in, Plex's titles and their pictures come from your Plex server and Plex's own artwork, at the addresses Plex gives (its own and its partners' image hosts); signing out forgets the token on the TV and asks plex.tv to drop it. *Home Settings* → *Status icons* reads only whether the TV has Wi-Fi or Ethernet, a Bluetooth audio device and a mounted USB drive, and only while the row is on: on Android 12 and newer it asks for *Nearby devices* (BLUETOOTH_CONNECT) for the Bluetooth part, and none of it leaves the TV. With *Shelf* → *Shelf order* on *Last opened first* (Google TV and Android TV), the TV keeps a list of the apps you opened from Free My TV, newest first and without times, only to order the shelf: it never leaves the TV, and switching back to *My order* deletes it. On LG, with *Home Settings* → *Return to Free My TV* on (it starts off), Free My TV reads which app is in front, through the TV's own remote control API, for at most 15 minutes after an app is opened from it: that never leaves the TV. Your settings stay on your computer and your TV.


## Contributing

Ideas, fixes and reports from your TV are welcome: [CONTRIBUTING.md](CONTRIBUTING.md) is the short version of how.

## Credits

- Built upon **[Free My TV](https://github.com/simbasjungles/free-my-tv)** by [@simbasjungles](https://github.com/simbasjungles) (MIT) — the core ad-free launcher, Google TV / webOS / Tizen architecture, safety watchdog, and home screen features.
- Features and visual themes adapted from **[Weatherglass TV](https://github.com/faizaldjoo/weatherglass-tv)** by [@faizaldjoo](https://github.com/faizaldjoo) (`xACTDx`, MIT) — Ink Mountains live weather sky, weather icons, Lite theme, RTSP CCTV concept, Prayer Times, Exchange Rates, Greeting, TV Status, and LAN control dashboard.
- Daily exchange rates by [Frankfurter](https://frankfurter.dev/) (ECB reference rates).
- Waving hand & supplemental icons from [Phosphor Icons](https://phosphoricons.com) (MIT).
- Original Free My TV was built with [Claude Code](https://claude.com/claude-code).
- The LG version builds on what [@danielthejoker18](https://github.com/danielthejoker18) found in [FreeMyTvWebOS](https://github.com/danielthejoker18/FreeMyTvWebOS) (MIT): installing through Developer Mode and opening apps through the TV's service bus.
- On Samsung TVs it installs with [TizenBrew Installer](https://github.com/reisxd/TizenBrewInstaller) by [@reisxd](https://github.com/reisxd).
- This product uses the TMDB API but is not endorsed or certified by [TMDB](https://www.themoviedb.org/).
- Links to the titles in the streaming apps by [Watchmode](https://api.watchmode.com/).
- Picks without a key (LG and Samsung): show data and pictures by [TVmaze](https://www.tvmaze.com/) (CC BY-SA 4.0).
- Weather data by [Open-Meteo.com](https://open-meteo.com/) (CC BY 4.0). Prices from the [Binance](https://www.binance.com/) public API.
- Icons: [Material Symbols](https://fonts.google.com/icons) (Apache 2.0). Font: [Inter](https://rsms.me/inter/) (SIL OFL 1.1). Coin logos: [cryptocurrency-icons](https://github.com/spothq/cryptocurrency-icons) (CC0). Samsung app logos: [Simple Icons](https://simpleicons.org) (CC0).
- The QR code encoder follows Project Nayuki's [QR Code generator](https://www.nayuki.io/page/qr-code-generator-library) (MIT).
- Not affiliated with Google, TCL, LG, Samsung or any streaming service. App names and logos belong to their owners.

## License

[MIT](LICENSE). Fork it, change it, ship it.
