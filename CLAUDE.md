# Free My TV: notes for Claude

A home screen for Google TV and Android TV that replaces the stock one, plus a settings app that switches between
Free My TV and the TV's original home screen. A plain Android app in Java, built without Gradle by `build.sh`.
LG TVs (webOS) and Samsung TVs (Tizen) get the same home screen as a web app: `web/`, packed by `webos/` and `tizen/`
(see below).
The website (freemytv.io) is in `docs/`: static HTML, CSS and JS, no build step. A push to `main` that changes it
publishes it to GitHub Pages (`.github/workflows/pages.yml`). `docs/index.html` (English) and `docs/pt/index.html`
(Brazilian Portuguese) are the same page in two languages, so change both; visitors from Brazil land on the
Portuguese one by themselves, and the PT/EN switch in the menu is remembered.
Before you push, run `tools/check.sh`: the Google TV build, `translate.py --check`, the LG and Samsung packages, ES5 in
`web/` (syntax and the newer calls old TVs lack) and the CSS they can't use. Every pull request runs it too
(`.github/workflows/check.yml`), with JDK 17, build-tools 34.0.0 and android-34: a newer SDK here can let through a
call that fails there.

The person you're helping may not be technical. Keep it short and friendly, say what you're about to do on their TV
before you do it, and let them do the taps on the TV.

## Always

- Google TV's setup app (`setupwraith`) goes off before the stock home screen and comes back after it, everywhere
  (`targets` order, `applyOriginal`, `revertHomeNow`, `verifyNow`): with the home screen off and it on, its
  RecoveryActivity takes Home, and a restart there factory-reset a Xiaomi. If it can't go off, the home screen stays on.
  The Kalley 43G200 (`R3_GTV`) turns it back on at every start and boot-looped without its home screen, and a Huawei
  TV (HarmonyOS) stopped at its logo at the first restart after the switch (back only with a factory reset): the
  switch refuses on both (`HomeMode.BRICKS`, Huawei by brand or by `com.huawei.system.BuildEx.getOsBrand()`), and
  the boot check or an update takes one already in Free My TV mode back to *Original*. CVTE firmware that starts its
  Home as `MAIN + HOME + COMMON_HOME` (`ro.CVT_EN_COMMON_HOME_INTENT=1`, read through the TV's ADB) is refused the same
  way (`HomeMode.bootStalls`, `BootHome`): with its launcher off nothing answers before the first unlock, and an HQ
  Screen HQS32NKHM stopped at its logo with ADB closed (#574). A Home of ours that answers there must ship turned off
  and be turned on only on those boards: `HomeActivity` itself made `directBootAware` outranks Android's FallbackHome at
  every start of every TV with file-based encryption, in *Original* mode too (#576, #578). On a phone (`HomeMode.phone`:
  telephony, no leanback, not in TV mode) the settings say the APK goes on the TV, and the switch refuses. On Amazon Fire TV (Fire OS: `HomeMode.AMAZON`), Amazon's launcher keeps the Home button (`priority=950`
  on `CATEGORY_HOME`) and `set-home-activity` is ignored, so Free My TV mode there is only the accessibility service
  (`RemoteKeyService`) and the state file: when the window of `com.amazon.tv.launcher` comes up (a Home press, a wake),
  the service brings our home screen's task back with `moveToFront`, not an activity start, which Fire OS holds for
  seconds after Home (#479); it starts `FireHomeActivity` only when there is no home task. Nothing is turned off (no
  `com.amazon.*` package ever is, `mayTurnOff`), so *Original* and the watchdog give the Home button back by the state
  alone. The TV's own ADB never answered the app on the Fire TVs tried (AFTSSS, AFTBR92D74), so the person turns the
  service on in the TV's *Settings* > *Accessibility* (the Home Screen choice says so while it's off, and a Fire OS
  update can turn it off again), and what needs ADB stays Unavailable (`Capabilities.adb`); where ADB answered once
  (`adbAuthorized`), the switch turns the service on and *Original* also runs its usual steps (the screensaver only
  if it is ours). No remote button is ours there, so the service drops its key filter when it connects (no key waits
  on it). TV Settings is the launcher's own window: opening it from our screens holds the takeover for 6 s
  (`HomeMode.holdHome`), and so does the Amazon Appstore, which hands off to a page of the launcher
  (`HomeActivity_vNext`, `NAVIGATE_TO_GAMES`; AFTKRT, Fire OS 8.1.8.6, #628). A second Home press within a second and
  Home inside TV Settings show no window change of the launcher's: its `com.amazon.tv.launcher.HOME_PRESSED` broadcast,
  sent at every press, brings us back there (#616, tested on an AFTKM), hold or no hold.
  `FireHomeActivity` answers HOME there and is off everywhere else (in the manifest; `App.fireHome` turns it on only on
  Fire OS), so no other TV has two home activities (#467).
- Never turn off an app that saved a Wi-Fi network: Android deletes its networks and Original can't bring them
  back (`wifiOwners` in `HomeMode`). When the Wi-Fi service doesn't answer, the switch stops on Wi-Fi, and the boot
  check leaves the setup app and the stock home screen for later.
- Never commit `config.properties`, `*.keystore` or any key.
- Never uninstall or clear the data of system apps; only `pm disable-user --user 0`, through `HomeMode`, so
  *Original* can bring it back.
- Don't change the TV's picture, sound, network or account settings.
- Keep the way back working: the *Original* mode and the watchdog.
- Nothing in the manifest that is on by default is `directBootAware` or lists `COMMON_HOME`: before the first unlock
  Android picks the Home among direct-boot-aware activities (ours would come before its FallbackHome), and CVTE boards
  start theirs with `COMMON_HOME`, so *Original* mode started on Free My TV (#578). Such a component ships with
  `android:enabled="false"`, the switch turns it on and *Original* and the watchdog turn it off again;
  `tools/test-manifest.sh` (in `tools/check.sh`) checks the manifest.

## Installing it for someone

1. **Ask** for the TV's IP address and their city, if they didn't say.
2. **Tools:** a JDK 17+, the Android SDK command-line tools (build-tools 34+, platform android-34) and adb. Check
   what's already there (`java -version`, `$ANDROID_HOME`, `adb version`) and install only what's missing.
   - macOS: `brew install --cask temurin android-commandlinetools android-platform-tools`, then
     `sdkmanager "build-tools;34.0.0" "platforms;android-34"`.
   - Linux: OpenJDK 17, Android's command-line tools and adb from the package manager, then the same `sdkmanager` line.
   - Windows: Git Bash (what Claude Code runs there; `build.sh` handles it) or WSL, then as on Linux.
3. **Settings:** run `./build.sh` once; it creates `config.properties`. Fill in `latitude` and `longitude` (decimal
   degrees) and `city` for their city, `tmdb_region` (two-letter country), `show_crypto`, `currency` and `temperature` to match.
4. **The TMDB key is theirs and secret.** Ask them to create one (free: themoviedb.org → Settings → API) and paste it
   after `tmdb_key=` in `config.properties` themselves. Don't ask for it in the chat, never print it, never commit
   it. If they paste it in the chat anyway, put it only in `config.properties`. With the release's APK (no
   `config.properties`), they add it on the TV themselves: Home Settings > TMDB key (a QR code for their phone, or typed).
   Without a key everything works except the picks and their photos on the screensaver (photos they send themselves
   still show).
   The same goes for the optional `watchmode_key` (free, watchmode.com; makes picks open the title's page): theirs, secret, only in `config.properties`, or sent to the TV in Home Settings > Watchmode key.
   And for `plex_url` and `plex_token` (Google TV only; their Plex server's newest titles join the picks): the token opens
   their Plex account, so suggest a Plex Home managed user's (the README says how), and it goes only in `config.properties`.
   The optional Immich key (with `immich_server`, their own Immich server: My Photos come from it) is even more theirs:
   it opens their photos, so it never goes in `config.properties` or the APK. They send it in their own terminal with
   `python3 tools/send_key.py <IP> immich_api_key` (Android 9+), which asks for it without showing it (yours can't
   answer that).
5. **Build:** `./build.sh` → `FreeMyTV.apk`. Keep `freemytv.keystore`: updates must be signed with the same key.
6. **Install:** `adb connect <IP>:5555`. The TV asks *Allow USB debugging?*: tell them to accept and tick *Always
   allow*. Then `adb install -r FreeMyTV.apk`. If it hangs, Google Play Protect is asking on the TV (Android 14:
   *Risky app blocked*, "built for an older version of Android", since targetSdk is 33): they choose *More details* →
   *Install anyway* (updates don't ask that again; 2.0 over 1.5 got *Harmful app blocked* on a Philips Android 14 TV,
   the release's own APK, and *Install anyway* finished it: #611, cause unknown, only the owner can appeal). Always through adb: an APK opened on the TV (a file manager, a browser)
   can get *App blocked to protect your device*, with no way past it, where Play Protect blocks sideloaded apps with an
   accessibility service or a notification listener (#378). On TCL, also `adb shell "appops set io.freemytv AUTO_START allow || appops set io.freemytv APP_AUTO_START allow"`
   (some firmware calls the operation `APP_AUTO_START`; this tries both):
   TCL's `TclAppBoot` blocks background jobs by default, so the switch (and the watchdog) never run. The log shows
   `forbid bind service ... ModeJob`. An uninstall takes the permission back (moving from their own build to the
   release means uninstalling, #375), so run it after every new install. When a switch's job hasn't started 10 s after
   the request, the settings screen says so instead of showing *Original* again, and on TCL it shows this command
   (`ModeJob.started`, #364). Some TCL firmware has neither (a 2024 MediaTek Google TV, Android 14, has no
   `TclAppBoot`): both names answer `Unknown operation string`, and nothing needs allowing.
   Some TCL firmware (a "Smart TV Pro", Realtek RTD2880, Android 11, build `RP1A200622.001`; the same TV as #264) also
   has a second, separate background killer, `TGuard` (`com.tcl.guard`), which kills the app's processes about a second
   after any other app comes to the front. The switch's benchmark opens the original home screen a few times (that's
   the launcher flashing by during "Measuring…"), so TGuard can kill `ModeJob` there (log: `TGuardMemoryManagerKillHandler
   ... tguard-kill`, then `Scheduling restart of crashed service io.freemytv/.ModeJob`). The JobScheduler runs the job
   again by itself within a minute or two, and a benchmark that fails only logs now (it used to read as "Couldn't turn on
   Free My TV: Read timed out", #277). Tell them: if the settings screen closes on the stock launcher, wait a minute or two, then press
   Home; Free My TV opening confirms the switch. No `adb`/`appops` setting turns TGuard off (its content providers aren't
   exported to the shell user).
   Chromecast with Google TV (Android 14) refuses port 5555 even with USB debugging on: have them turn on *Wireless
   debugging*, pair with `adb pair <address:port> <code>` (the code is on the TV), then run `adb tcpip 5555` over that
   connection. It closes again at every restart (Wireless debugging turns itself off; `persist.adb.tcp.port` is
   refused), and until `adb tcpip 5555` runs again *Original*, the watchdog and the boot check can't reach ADB. Tell
   them before the switch (#195). Google TV's voice results for films and shows come from its home app (launcherx),
   which Free My TV mode turns off; ADB can't turn off only its home activities, so tell them before they switch.
   Casting to a Chromecast with Google TV stops too: its Cast receiver (`mediashell`) takes its device certificate from
   the setup app (`setupwraith`) when it starts, and answers senders' device check empty without it (#537). The shell
   can't turn off only `RecoveryActivity`, so the setup app goes off whole; tell them before they switch.
   On a Mac, `adb connect` can fail with `No route to host` while the TV answers (`nc -z <IP> 5555` connects): macOS's
   Local Network privacy blocks the adb server that adb starts in the background. Start it from the same terminal
   instead (`adb kill-server; adb nodaemon server &`), or allow the terminal app under System Settings → Privacy &
   Security → Local Network.
7. **Tell them what the switch does** before they make it: the home screen and screensaver change, a short list of
   promo apps is turned off (never uninstalled), and *Original* brings it all back. On TCL, the remote's Netflix,
   YouTube and Prime buttons keep working through a small accessibility service that only reads those buttons
   (*Free My TV* → *Remote Buttons* picks what each opens); *Original* turns it off. On TCL's Android 11 there's no
   service (the TV moved the volume twice with it), so there the buttons work only on Free My TV's home screen. On
   Xiaomi TVs whose remote has no Home button, the same service makes its Mi button open Free My TV instead of PatchWall.
8. **They switch on the TV:** *Free My TV* → *Home Screen* → *Free My TV*. The app uses the TV's own ADB on
   127.0.0.1 with its own key, so the TV asks once more to allow debugging. Don't switch modes from the computer.
   Before they switch, run `adb disconnect <IP>:5555` (connect again for step 9): on Android 8 to 10 the TV can hand
   its answer to a computer that's still connected (#221).
   If the TV's Wi-Fi was saved during its first setup (or by its stock home screen: the message says which), the
   switch stops before changing anything and asks them to forget the network and connect again in Settings (Network &
   Internet); then the switch goes through. `adb logcat -s FreeMyTV` names every app that saved one ("Wi-Fi networks
   saved by"). Saved networks out of range don't show in Settings: find the ones with
   `cname=com.google.android.tungsten.setupwraith` (or the home screen's package) in `adb shell dumpsys wifi` (each
   block starts with its `ID:`), and with their OK remove them with `adb shell cmd wifi forget-network <id>`. The
   check reads every `cname=` in that dump: from Android 11 each network shows up more than once (ConfigurationMap's
   `mPerId=` holds every user's, which `forget-network` can't reach), and a Passpoint profile's block has one too
   (#411).
9. **Check:** `adb logcat -s FreeMyTV` shows what the switch did.

## Installing it on an LG TV (webOS)

On LG it's an app, installed through LG's Developer Mode, and it changes nothing else on the TV: LG's home screen
stays, and Free My TV opens with a long press of a number key.

1. **Ask** for the TV's IP address and their city, if they didn't say. Tools: Python 3 and OpenSSH (`ssh`,
   `ssh-keygen`), already on macOS, Linux and Windows 10+.
2. **On the TV** (they do it): LG Content Store → *Developer Mode* → sign in with a free LG developer account
   (webostv.developer.lge.com) → *Dev Mode Status* on (the TV restarts) → *Key Server* on. It shows the IP and a
   passphrase.
3. **Settings:** the same `config.properties` as on Android (the first `python3 webos/build.py` creates it). The
   TMDB key rules above apply.
4. **Build:** `python3 webos/build.py` must end with `Built FreeMyTV-webos.ipk`.
5. **Install:** the first time needs the TV's passphrase, typed by them: ask them to run
   `python3 webos/install.py <IP>` in their own terminal (yours can't answer its prompt, and the passphrase doesn't go
   in the chat). It keeps the unlocked key in `~/.ssh/freemytv_webos_<IP>` (dots as underscores), so later updates
   run from your terminal with the same command. The TV's SSH host key is kept in `~/.ssh/freemytv_known_hosts` and
   checked from then on (a TV whose Developer Mode was set up again is refused until its line there is deleted, #474),
   and a TV that got a new address uses the newest key saved, with the Key Server off (`install.saved_key`, #475; also
   `renew.py` and `apps.py`). On a TV that isn't 4K (`getSystemInfo` says `"UHD":"false"`), it
   changes the package's `resolution` to 1280x720 before copying it: LG's Full HD and HD sets draw apps at that size,
   and a 2019 HD one (webOS 3.9) showed a 1920x1080 app in its top-left two thirds (#402). `--1080p` installs it as
   built; `python3 webos/build.py --hd` builds it at 1280x720.
6. **Tell them:** while Free My TV is open, holding a number key pins it to that key (on a remote without number keys,
   it's in LG's app list on the home screen). Developer Mode lasts about 40 days; *EXTEND* in that app renews it, or
   `python3 webos/renew.py <IP>` from the computer that installed it, on a schedule if they like (if it runs out, the TV
   removes developer apps, and installing again brings it back). `--uninstall` removes Free My TV.
   *Home button* (Home Settings, `Prefs.homeReturns`, off by default; `TV.canReturnHome` on every LG) makes Free My
   TV the home screen: the page calls the service's `returnHome`, which keeps the watch *Return to Free My TV* starts
   for one app (`startWatch`, below) running for every app and across power-off. It has its own key (`fmtv.homeKey`: the
   TV gives a key what was allowed when it was paired and never prompts again for it, so the app list's `fmtv.ssapKey`
   gets 401). Free My TV opens when `com.webos.app.home` or no app (`""`) comes to the front, at most 5 times in 30 s
   with no other app in between (a Free My TV that doesn't stay leaves the person LG's home); an input
   (`com.webos.app.livetv`, `hdmiN`) goes straight from app to app. *TV home screen* in the drawer (`TV.smartHub` on LG,
   only while it's on) holds it until another app comes up. There is one watch at a time: while the Home button is on,
   *Return to Free My TV* is neither armed nor offered.
   A persistent activity (`io.freemytv.home`) starts the service at power-on. `webos-service` completes an activity when
   its message is answered, which deletes it, so `returnHome` completes it first with `restart: true`; it then fires
   every 5 minutes too, a no-op while watching. The activity manager only starts 33 s after a cold boot (LG's home is up
   at 15 s) and nothing of a Developer Mode app runs before it, so Free My TV is in front at about 40 s; triggers on
   other services, `getDetails` and `list` are denied. With the TV's Quick Start+ on, off is a sleep the service
   survives, and Free My TV is back in a second. After a power cut the TV's boot manager opens Live TV, an input like any
   other: nothing is launched over it until Home. Tried on a 2025 OLED65G57LW (webOS 25, 43.21.96) only; a set that
   never sends an update (webOS 7.6, #432) is asked every 2 s instead, run against a stand-in only.
7. **Empty shelf on webOS 3** (user agent Chrome 38): the app can't list the TV's apps there (`listLaunchPoints`
   denied, no `getAppLoadStatus`, and the remote control API answers `invalid origin` to file:// pages). Run
   `python3 webos/apps.py <IP>`: the TV asks them once to allow it, then build and install again. It writes
   `webos-apps.local.json` and `webos-icons.local/` (git-ignored), which only the LG build packs, never `--generic`.
   Again after they install or remove apps. Where the TV resets plain connections on port 3000 (a 2024 set, #355), it
   uses the same API over TLS on 3001, and fetches the icons over https (#357).

## Installing it on a Samsung TV (Tizen)

On Samsung it's an app too (Tizen 2.3+: 2015 and newer, one 2015 TV reported, #317; TizenBrew needs 2017 and newer), installed through Samsung's
Developer Mode; Samsung's home screen stays. Two ways:

- **The release, no tools:** TizenBrew Installer (github.com/reisxd/TizenBrewInstaller) installs the latest GitHub
  release when they type `simbasjungles/free-my-tv`, and on 2023+ TVs signs it with their Samsung account. That build
  has no TMDB key built in (they type theirs in *Home Settings* → *TMDB key*) and takes the city from the TV's time
  zone. Walk them through the README's steps.
- **Their own build** (their city, their TMDB key), below.

1. **Ask** for the TV's IP address and their city, if they didn't say.
2. **On the TV** (they do it): *Apps* → type `1 2 3 4 5` on the remote → *Developer mode* on, *Host PC IP* = this
   computer's IP → restart the TV.
3. **Tools:** Samsung's `tizen` command to sign (Tizen Studio's CLI, or Samsung's Claude Code plugin
   `tizen-sdk-skills` from github.com/Samsung/tizen-agent-skills, which installs it and makes Samsung certificates),
   and `python3 tizen/install.py` to install, which speaks SDB itself. `tizen` runs on Java; Samsung's `sdb`, its new
   `tz` and Tizen Studio's installer (with its own JDK) are Intel binaries on macOS. On Apple Silicon without Rosetta,
   take the CLI from Samsung's package repository (download.tizen.org/sdk/tizenstudio/official, `pkg_list_macos-64`;
   check each zip's SHA256 there): unzip the `data/` of `new-common-cli`, `certificate-generator`, `sdk-utils` and
   `sdk-utils-core` into `~/tizen-studio`, then write `~/tizen-studio/sdk.info` with three lines,
   `TIZEN_SDK_INSTALLED_PATH=<that folder>`, `TIZEN_SDK_DATA_PATH=<home>/tizen-studio-data` and `JDK_PATH=<a native
   JDK 17's .jdk folder>` (Homebrew: `/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk`). That `tizen` signs natively.
4. **Certificate, once:** 2023+ TVs (Tizen 7+) need a Samsung certificate, made with their Samsung account for this TV
   (its DUID): the plugin's Samsung profile opens the browser for them to sign in, or Tizen Studio's Certificate
   Manager does it. 2015-2022 TVs take a Tizen certificate (`tizen certificate`, then `tizen security-profiles add`
   and `tizen cli-config "profiles.path=<home>/tizen-studio-data/profile/profiles.xml"`; on macOS the passwords go to
   the login Keychain). Certificate passwords are theirs: they type them in their own terminal, never in the chat. On Linux those passwords live in the GNOME keyring: `tizen package` reads them by running `secret-tool`, which a headless shell (a WSL install, a container) has not, and `security-profiles add` writes no `.pwd` file, so signing stops at `CertificationException: Invaild password` even though `keytool` opens the `.p12` with that same password. Leaving the profile item's `password=""` makes the CLI ask instead, and answering that prompt (a pseudo-terminal, not a pipe: without a console it throws a NullPointerException) signs it.
   Under a Turkish locale (Java's default follows macOS's language, not `LANG`; `java -XshowSettings:locale -version`),
   `tizen certificate` makes no `.p12` and prints no error (it may even exit 0): its generator
   (`tools/certificate-generator/KeyCertGeneratorApi.jar`), run by hand with the arguments the CLI gives it (bare, it
   only asks for `-cg`), says `Cannot create RSA private key from decrypted stream` (the dotted İ).
   `export JAVA_TOOL_OPTIONS="-Duser.language=en -Duser.country=US"` before `tizen` and before `tizen/build.py --sign`
   (macOS, CLI 2.5.25, JDK 17 and 21).
   The generator's version decides the root: 0.1.5 (what the repository gives now) issues under "Tizen Developers
   Root Class" (from 2026-11-17), which a 2017 Tizen 3.0 TV answers with a bare `install failed[118]`, while 0.1.4's
   "Tizen Developers Root" installs there (#597; the two differ only in `certificates/developer/tizen-developer-ca.cer`
   and the jar). On a 2017 or older TV use 0.1.4 (`binary/certificate-generator_0.1.4_<os>-64.zip`, swapped into
   `tools/certificate-generator` before `tizen certificate`); `tizen/install.py` names the new root on a 118
   (`new_tizen_root`). The old root and every certificate under it, the release's included, end on 2027-01-01: whether
   TVs check that date at install isn't known (they take the distributor chain that expired in 2022), and which years
   know the new root isn't either. A release signed under another author certificate doesn't update the installed one.
5. **Settings:** the same `config.properties`; the TMDB key rules above apply.
6. **Build and sign:** `python3 tizen/build.py --sign <profile>` must end with `Built FreeMyTV-tizen.wgt (...,
   signed with "<profile>")`.
7. **Install:** `python3 tizen/install.py <IP>`: it pushes the app over SDB (port 26101), installs it with the TV's
   `0 vd_appinstall` and opens it with `0 was_execute` (tested on 2016 Tizen 2.4, 2017 Tizen 3.0, 2019 Tizen 5.0, 2020
   Tizen 5.5 and 2024 Tizen 9.0 TVs, and reported on a 2015 Tizen 2.3 one; Tizen 2.x has no `sdk_toolpath`, so it
   pushes to `/opt/usr/apps/tmp`; on 2015 firmware `developerMode` on port 8001 can read 0 while SDB works, and SDB
   resets the connection when the TV's Host PC IP isn't this computer's current one); it only reports success
   when the TV says `install completed` (`cmd_ret:0` comes after failures too). `--uninstall` removes
   it; some TVs' sdbd doesn't answer that, and then it's removed on the TV (Apps, Settings, Free My TV, Delete).
   A bare `install failed[118]` (Tizen 2.4 gives no reason) can be a copy left by an earlier failed install, signed
   with another certificate and not shown on the TV: `--uninstall`, then install again (2016 KU6640 and KU6400, #349;
   the KU6400 took the Tizen certificate after that, while a Samsung one, Public with its DUID, kept getting 118). Still
   118 after that, for a package id the TV has never seen and from Samsung's own `tizen install` with an install
   permit: first try what fixed a UA40K5300 on the same platform, a SHA-256 signature and a Tizen certificate
   ([`tizen/install-118.md`](tizen/install-118.md), #417; recent Tizen Studios sign with SHA-512, which 2.3 and 2.4 reject). The
   signer patch there changes their Tizen Studio, so ask first. If it still fails, the model refuses developer installs
   (a 2016 Full HD K5670, `16_HAWKM_FHD`, #349): suggest a Google TV streamer on HDMI.
   `download failed[116]` comes within milliseconds, before any certificate check, for any package: the TV has too
   little storage left for apps. A 2020 UE55TU7020 (#490) even refused a minimal app, while TizenBrew Installer said
   "Package installed" anyway; with ~70 MB freed (Settings, Support, Device Care, Manage Storage) and a restart, the
   install went through. `install.py` says so.
   On a 2015 UN55JU6800 (Tizen 2.3, `15_HAWKM_UHD_2D_SC`) every package asking for `tv.inputdevice`, `application.launch`, `tv.window` or the Samsung `network.public` privilege was refused with `install failed[PKGMGR_ERROR]` at the same point, while the same files without them installed; changing the manifest also has to go through `--uninstall` first, since the TV refuses a changed one as an update. Once that TV was signed into a Samsung account, the build carrying none of those privileges launched apps and switched to the TV source anyway, so try that before buying a certificate: the same set does not trust the `VD DEVELOPER Partner CA Class` that issues them now, and refused even a minimal package signed with one (the DUID from port 8001 published as `uuid:` was accepted by the certificate tool).
   With Samsung's tools instead: `sdb connect <IP>`, `tizen install -n FreeMyTV-tizen.wgt -t <serial from sdb
   devices>` and `tizen run -p FreeMyTVio.FreeMyTV -t <serial>`. Updates need the same certificate: the TV refuses
   one signed by another (uninstall first). A retail TV's sdbd only takes files (`filesync_support:push`): nothing
   can be pulled from it. To look inside the running app, `0 debug FreeMyTVio.FreeMyTV 300` over SDB opens it with
   a Web Inspector port (Runtime.evaluate works on Tizen 3; screenshots don't; Tizen 2.4 doesn't answer it, nor
   `0 vd_applist`). Tizen 2.3 (a 2015 UE48JU6075) answers it on port 7011, one WebSocket connection per launch
   (`ws://<IP>:7011/devtools/page/1`; `0 kill FreeMyTVio` first to launch it again), and `0 applist` lists its web
   apps (not the native ones, below).
8. **Tell them:** *Autorun Last App* in the TV's settings (under Start Screen Options; where it is changes by year)
   makes the TV turn on into Free My TV on a 2017 set; 2019 and 2020 sets don't reopen Developer Mode apps with it
   (#356), so there they move it to the first place in the Home bar. A Tizen Web Service declared `on-boot` that
   reopens it when the TV comes on worked on a 2019 RU7099 and a 2020 Q80T (a fork's opt-in build, #356), but only
   signed with a Partner-level distributor certificate bound to that TV's DUID, which the person requests from Samsung
   with their own account (Samsung decides who gets that level): the release and TizenBrew's builds can't carry it,
   a build with another author certificate means uninstalling first (Home Settings and the TMDB key go with it), and
   certificates, their passwords and the DUID never go in the chat.
   *Home button* (`samsung_home_button=true` in their own build, then Home Settings, `Prefs.homeReturns`;
   `TV.canReturnHome`, not Tizen 2) brings Free My TV back when Home is pressed in an app opened from it: no app may
   take Samsung's Home key, so `watchBack` asks the TV's own server (`GET 127.0.0.1:8001/api/v2/applications/<id>`,
   `visible`) while that app is in front, and once it isn't (twice in a row), `comeBack` opens Free My TV
   as an app control. A hidden page's timers fire once a second, so the second reading is asked from the first one's
   answer (about 30 ms): HBO Max and Disney+ read "not visible" for one second at the Home press, then "visible" again
   behind Smart Hub (a 2024 QN55S90D, Tizen 9.0, #566). The start of `com.samsung.tv.homeupdateview` in
   `getAppsContext()` (Smart Hub's view, up for a few seconds at each Home press there; not a documented name) brings
   it back too, the only sign for apps the server never calls visible (every Developer Mode app on a 2024 QN85CD,
   #567: the questions stop after 50, that watch goes on). `tests/WebHomeButtonTest.js` runs it on a stand-in TV. It
   can't tell Home from anything else that takes the screen (another input, an app opened by voice or from a phone).
   Tested on a 2023 QN55Q60C (Tizen 9.0) and those two; a 2020 UN58TU7020 (Tizen 5.5) installed it too, and there
   the page stayed running behind Netflix and through standby wakes, where the release's started again (#593). A 2017
   UE55MU6449 (Tizen 3.0) answers that GET with 401 from the network, by every id tried (#560; from the TV itself not
   known yet): a 401 or 403 ends the watch with a console warning (Web Inspector, step 7). What it needs:
   `background-support="enable"`
   (without it the page freezes once hidden, and nothing is asked), the manifest's `<tizen:app-control>` with
   `reload="disable"` (without it the page loads again: 2 to 5 s instead of 0.8), and the app's Smart Hub number.
   The two manifest pieces go in only with that setting (`manifest_for` in `tizen/build.py`), never in the release,
   until someone has installed and updated such a build on older TVs: every TV reads the manifest, the feature on or
   off; Samsung's FAQ says to leave `background-support` on "disable" (the page then runs behind every app: `resting()`
   in home.js keeps it from fetching or drawing there); and Tizen's reference says `reload` with `required_version`
   under 2.4 fails to install (ours is 2.3; Tizen 9 took it anyway, and Samsung's own guide for 2015 TVs pairs it
   with a `devel.api.version` 2.4 metadata line, untried here). A 2018 UE55NU7023 (Tizen 4.0, #527) took it too, as a
   first install after `--uninstall` (no update tried), and there YouTube, opened from the shelf and left with Back,
   brought Free My TV back instead of Smart Hub's empty page.
   The Smart Hub number (`HUB_IDS`; `0 vd_applist` over SDB lists each `app_id`): by its Tizen id the server doesn't
   know the built-in apps, and says YouTube (`9Ur5IzDKqV.TizenYouTube`, which runs as `com.samsung.tv.cobalt-yt`) is
   never visible; by the number its `visible` follows the screen, on that Tizen 4.0 TV too. Of the answer, only
   `visible` tells: there `running` stayed false for YouTube in front and read true for Netflix behind, and SDB has no
   other source (`0 runningapps` and `0 getappinfo` are refused; `0 vd_applist` has no state).
   The app's own status listener (`addAppStatusChangeListener`) says nothing there, and a POST to that
   server from the app is refused (from a computer it works). A Tizen Web Service could watch without the page, but it
   needs a Partner certificate (see `on-boot` above).
   *Smart Hub button* (`samsung_hub_shortcut=true`, their own build; `TV.canOpenHub`, `TV.smartHub`): a drawer shortcut
   that opens Samsung's home (`com.samsung.tv.csfs`), for TVs where another tool (Vetro, #469) made Free My TV the Home
   app. It is never watched by `watchBack`. The same entry was tried on one 2023 CU7000 (Tizen 9), nowhere else.

## Releases

Every release carries `FreeMyTV.apk` for Google TV and Android TV, built with `./build.sh --generic` (no
config.properties: no key, and `Place` takes the city, the currency and the region from the TV's time zone through
`app/assets/zones.json`) and signed with the project's release key, which lives only on the owner's Mac
(`~/.freemytv/release.keystore`, its password in the login Keychain as `freemytv-release-apk`):
`FREEMYTV_KEYSTORE=~/.freemytv/release.keystore FREEMYTV_KEYSTORE_PASS="$(security find-generic-password -s
freemytv-release-apk -w)" ./build.sh --generic`. Sign every release with that key: Android refuses an update signed
by another, and people who built their own must uninstall it before installing the release.

TizenBrew Installer takes the first `.wgt` of the latest GitHub release, so every release carries
`FreeMyTV-tizen.wgt`: built with `--generic` (no config.properties: no key, the city from the time zone) and signed
with a Tizen certificate (`--sign`), which 2017-2022 TVs install as it is; on 2023+ TVs the installer signs it again
with the person's Samsung certificate. Sign every release with the same author certificate: older TVs refuse an
update signed by another. `python3 webos/build.py --generic` makes the LG `.ipk` that goes along.
The release's `FreeMyTV.apk` updates itself (`Updates`: a weekly job, and Home Settings > Updates): it reads
`releases/latest`, so keep the asset named `FreeMyTV.apk`, sign it with the project's key, and raise `versionName`
(compared number by number with the tag, `v1.3.0` > `1.2`) and `versionCode` (Android refuses a lower one). Before
uploading, `apksigner verify --print-certs FreeMyTV.apk` must show the release certificate
(`b85d4ff69cb42bfb1837ee0279506363954470b16402a4165f2f095886d19204`, `Updates.RELEASE_CERT`): TVs refuse any other. Then
`python3 tools/homebrew_repo.py <the uploaded FreeMyTV-webos.ipk>` writes `docs/webos/apps.json`, the webOS Homebrew
Channel repository (https://freemytv.io/webos/apps.json, with that file's SHA-256), and a copy of the `.ipk` beside it:
commit both with the release. The Channel installs from freemytv.io, not from the GitHub release, because GitHub's
download redirect carries more headers than the TV's Node accepts ("Parse Error: Header overflow").

## Adapting it to another TV

Read first, change after. Read-only commands that tell you what the TV has:

```bash
adb shell getprop ro.product.brand; adb shell getprop ro.product.model; adb shell getprop ro.build.version.release
adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME
adb shell cmd role get-role-holders android.app.role.HOME
adb shell settings get secure screensaver_components; adb shell settings get secure screensaver_default_component
adb shell pm list packages -s     # system apps (-3 for the ones they installed)
```

Then, in the code:

- `HomeMode.DEBLOAT`: add the brand's promo, demo, store-mode and telemetry apps, one comment per line. Only those.
- `HomeMode.PROTECTED`: add the brand's system pieces: picture, sound, inputs and HDMI-CEC, the tuner and live TV,
  remote and Bluetooth pairing, setup, updates, system UI. When in doubt, protect it. `mayTurnOff` also refuses
  Android's own pieces (`CORE`: with the permission controller or package installer off, a TV may not start again) and
  factory menus (`FACTORY`), and `neededByTv` keeps on, on the TV itself, anything that asks for `TV_INPUT_HARDWARE`
  (the layer under HDMI and the tuner: off, inputs show "No signal") or receives the remote's Input key
  (`fusion.android.tv.demo` does on several MediaTek boards and a Philips, #611; it stays on everywhere, since on a JVC
  it holds the Bluetooth pairing screen and nothing in its dump says so, #615).
- `HomeApps.SHELF`, `LIVE_TV_APPS` and `HIDDEN`: the shelf apps, the brand's live TV app, apps to hide from All Apps.
- Build, install, have them switch on the TV, read `adb logcat -s FreeMyTV`, then have them switch back to
  *Original* once and confirm everything returned.

LG and Samsung: the web app above. Other TVs that don't run Google TV or Android TV: the way is a Google TV streamer on
HDMI (Chromecast with Google TV, Google TV Streamer, onn 4K, NVIDIA Shield). Set Free My TV up on the streamer.
The onn 4K Streaming Box (Amlogic S905Y4, Google TV 14 tested) ships no promo apps of its own, so `DEBLOAT` has no onn
entries; its system pieces are in `PROTECTED`. USB debugging opens ADB on 5555 there, as the app needs.

**Uninstalled while in Free My TV mode?** The apps it turned off stay off. Bring them back with
`adb shell pm enable <package>` (the `DEBLOAT` list and the stock home screen), then
`adb shell cmd package set-home-activity <stock home activity>` and
`adb shell settings put secure screensaver_components <stock screensaver>`. On an HY300 with JmLauncher, also
`adb shell setprop persist.sys.home.selectpkg ''`. On TCL, an older version may also have turned off
`com.tcl.channelplus` and `com.tcl.waterfall.overseas` (Live TV's channel source and TCL Channel): `pm enable` them too.
On TCL's Android 14 and newer, its held-Volume loop stays until a restart; without the key service it adds nothing.
To end it at once: `adb shell pkill -f 'freemytv-volum[e]'` and `adb shell rm -f /data/local/tmp/freemytv-volume.*`.

## The code

- Java 8 language level, minSdk 26 (Android 8), targetSdk 33. No Gradle, no libraries: only the Android SDK.
  Android 9 and older have no RenderNode (`Recording` wraps it, with a Picture there) and no `cmd role`. On Android 8 to 11,
  and on Android 12 and 12L under 3 GB of RAM (`Ui.LEGACY`), the home screen skips the GPU layers, draws blurred
  shadows from cached bitmaps (`Shadows`) and rounds images with a shader instead of clipPath: their GPUs (a Mi Box
  3's Mali-450) choked on those, and a 2 GB TCL on Android 12 went into swap with the layers (#361).
  Android 11 to 12L (API 30–32) run the screensaver as `ScreensaverAlone`, in the main process: AOSP starts their
  DreamActivity in the app's default process (13 moved it to the dream's own), and it only works with the dream in that
  process, which can't also hold a home activity (a Sony BRAVIA VH22 on Android 12 crashed with it in `:home`, #94).
  `res/values-v30` and `values-v31` pick it; Android 8 to 10 and 13 and newer (`values`, `values-v33`) keep
  `Screensaver` in `:home`. Keep both in step. `ScreensaverAlone` reads `Prefs` from another process than the settings screen's, so it calls `Prefs.reload()`
  when it starts (which also re-applies a new language; `HomeData` fetches the forecast again when the city changed).
  To check for newer APIs, compile against `platforms/android-26/android.jar`: only AGSL (`RuntimeShader`, guarded
  by a try/catch), `BitmapShader.setFilterMode` (guarded), `Recording.Node`, `Ui.Weighted` (the Android 9 font weight)
  and `Activity.setTranslucent` (guarded: TCL's Android 11 marks the home activity translucent, and the app just left
  stayed on screen over it) should come up.
- The home screen is drawn by hand on one Canvas (`HomeView`); the glass and the sky are AGSL shaders (`Shaders`,
  Android 13+, with a fallback for 8 to 12). Keep it at 60 fps: no allocations in `onDraw`, no work on the UI thread.
- Burn-in protection (*Home Settings*, `Prefs.burnIn()`, off by default: most TVs are LCDs, and OLED TVs shift their
  own picture): what stays on screen steps a few whole pixels every 90 s (`BurnIn`), around where it rests.
  `HomeView.drawChild` moves only the layers that stay (the clock and cards, the shelf glass and its icons, the corner
  buttons); the drawer, All Apps, the menu and Recents are open for a moment and would leave an edge uncovered.
  `SettingsView.onDraw` moves all of its content, not the background. The pointer's hit tests take the step off. Off,
  the step is always 0: nothing is moved.
- Some TVs draw their UI at 1280×720 on a 1080p panel (TCL's 1 GB models: `ro.surface_flinger.max_graphics_width`
  and `_height`, `ro.config.low_ram`). There every pixel and every MB counts: `Backdrop` builds its images at the UI's
  size (and the picks use TMDB's w1280), and the shelf logos have a copy at the resting size and one at the focused
  size, so both draw pixel for pixel.
- TMDB's API is reached at `api.tmdb.org`, TMDB's own mirror of `api.themoviedb.org` on the images' domain
  (`image.tmdb.org`): some ISPs block the other name (Jio in India, #327).
- `HomeMode` runs every switch as a background job (`ModeJob`) in the main process; the UI is in the `:home`
  process. The sleep timer's overlay (`SleepOverlay`) runs alone in `:sleep`, so its foreground service doesn't keep
  the home screen in memory under the app in front; the remote's key service lives in `:keys` (below).
  `Watchdog` goes back to the stock home screen after 3 crashes in 5 minutes.
  `Updates` (the release APK updating itself) runs there too: the week's check and Settings' OK are `ModeJob`s, one at
  a time, and they write `update.json`, which Settings only reads. The download must be this repository's release
  asset (its size and SHA-256 as GitHub lists them), newer than the app (versionName and versionCode) and signed with
  the release key (`Updates.RELEASE_CERT`); Android's installer always asks. A build made on a computer (not
  `--generic`, or another key) checks only when asked and never downloads.
  The boot check (`verifyNow`) takes Home and the screensaver back from the TV's own apps, never from an app the
  person installed and picked (`TheirChoice`: third-party, on, not one the switch turns off; #526); OK on *Free My
  TV* in Home Screen then runs the switch again and takes Home back (`HomeMode.homeIsTheirs`).
- The TMDB key given on the TV (`Prefs.tmdbKey`) wins over `Config.TMDB_KEY`; read it through `Recs.key()`. Its screen
  serves a one-time page (`KeyPage`: the TV's private IPv4 on Wi-Fi or Ethernet, never a VPN's or a public one, a random
  port and token, one POST, 5 minutes, and only while that screen shows) behind a QR code (`Qr`, byte mode, level M, after
  Project Nayuki's MIT encoder, whose notice stays in the file), and checks a key with TMDB (`/configuration`) before
  saving it. Never log it. Nothing may escape KeyPage's threads: `:home`'s watchdog counts it as a home screen crash.
  The Watchmode key has the same screen and page (`Prefs.watchmodeKey`, read through `Recs.watchmodeKey()`, checked with
  `/status/`), on Google TV and Android TV; on LG and Samsung it's typed, as the TMDB key there (below).
  On LG and Samsung the TMDB key is typed in Home Settings (no QR: a web app can't serve a page): `Prefs.tmdbKey()`
  (localStorage) wins over `CONFIG.tmdbKey`, and `Data.keyChanged()` fetches the picks again.
- Continue Watching gets `READ_TV_LISTINGS` with `pm grant` through the TV's own ADB only when picked in Home Settings,
  and again at the switch to Free My TV mode while it's still picked (`HomeMode.regrantWatch`); *Original* revokes it
  with `pm revoke`. Apps write Watch Next as they go to the background, often after Home brought us back, so while
  the row shows a `ContentObserver` on it reads the row again (`HomeView.observeWatch`, #579). Besides Watch Next it
  reads the preview channels named in `WatchNext.CHANNEL_NAMES`: "continue watching" in a few languages, and an app's
  own "history" (SmartTube writes no Watch Next rows, only a History channel). Their rows have no engagement time, so
  they're read by weight (newest first) and the newest takes the time the app was last opened from Free My TV
  (`WatchNext.noteOpened`, from `Recent.note`, whatever the shelf follows), each next one a millisecond less: they
  sort among the other apps' rows. An app never opened from here keeps 0, and its rows come last. Watch Next pictures load
  from the TV (`content://`, `android.resource://`) and from the https addresses the apps themselves left there (Netflix and JioHotstar do, #174), only through `NetPicture`:
  https, no host on the TV or the home network (redirects checked hop by hop), `image/*`, 4 MB, 10 s, and errors that
  never carry the address. Nothing else may be fetched from an address another app wrote. Besides those, the app talks only to TMDB, Open-Meteo, Binance, Watchmode (with a `watchmode_key`), RPDB (LG and Samsung,
  while Home Settings > Posters with ratings isn't Off: the posters' images, by TMDB id, with RPDB's shared free keys (`RPDB_FREE`) or the person's own; a poster that doesn't load is TMDB's for the next hour, `Data.posterFailed`), your Plex
  server (with a `plex_url`), your Immich server (with `immich_server` and its key), Trakt (with a `trakt_client_id`,
  once the person signs in on the TV), Plex's account and your Plex server (once the person signs in to Plex on the
  TV), your Jellyfin server (LG, with picks opening in Litefin, once the person signs in with Quick Connect:
  `web/jellyfin.js`), TVmaze (LG and Samsung, only with Home Settings' *Picks without a key* on, `Prefs.keylessPicks`, off by default,
  and no TMDB key: `fetchMaze` in `web/data.js`, shows only, pictures only from static.tvmaze.com and never past 1920
  wide on a `lite` TV) and GitHub's releases (Updates): new sources (such as Stremio) must not add network calls
  without the owner's OK.
- Plex sign-in (`Plex`, `:home` only, like Trakt): Plex's own row in *Continue Watching apps* (always listed when Plex
  is installed, and while signed in even without it) opens a small menu, sign in or out (or cancel a sign-in) and
  on or off, and shows Plex's TV code (plex.tv/link) while signing in; leaving Settings cancels a sign-in that's
  still waiting. The home screen says nothing about signing in: that row is the place. The token stays in `:home`'s private `plex` preferences, only travels in the `X-Plex-Token` header,
  never follows a redirect and is never logged. Continue Watching then mixes the server's in-progress titles in with
  the other apps' by when they were last watched (a next episode takes the time of the one before it, so Plex's order
  stays; up to `Plex.CONTINUE_MAX` rather than `PER_APP`) and ends with the Plex Watchlist, whose places on the server
  are remembered per title for 6 hours (`links`); the TV's own Plex rows (Google TV) are dropped once that list has titles, not before, and
  its pictures (`Plex.PICTURE` keys in `WatchArt`, on its network thread) come from the server, with its token
  (`Plex.picture`), or, for Plex's artwork (https addresses on Plex's and its partners' image hosts), through
  `NetPicture` like any app's, without a token. Plex
  shares its own row only through Google TV's Engage, which Android TV models never get (a Sony BRAVIA VH1).
  The server is one the account owns (one shared with it only when it owns none, and only with that server's own
  token), at the https addresses plex.tv lists, with the usual certificate checks and never plain http. Every failure
  it logs or shows is a `PlexError` or a class name (`Plex.why`): a JSONException's text holds the answer, which may
  have tokens in it. Turned off in *Continue Watching apps*, nothing is asked of Plex; a server that doesn't answer
  rests up to 8 minutes, and one that refuses its token (401 or 403: a share taken back) loses its list and is looked for
  again. Sign out forgets the token on the TV and asks plex.tv to drop it (`DELETE /api/v2/users/signout`, best
  effort, as Trakt's revoke). The row shows the account that typed the code on every Plex Home profile.
- Quotes (`HomeData`, Binance): one currency for the card (`Place.currency()`; converted from USDT, or dollars, where
  Binance lists no pairs in it). On Google TV and Android TV a coin row can be in dollars on its own (#486:
  `Prefs.coinUnit`, the row's third value on the Quotes widget's screen, offered only where the card isn't in dollars already): it
  asks for the coin's USDT pair in the same request, so no new pair or host, and a row whose unit changed shows no
  number until its new one comes (`checkUnits`). Home Settings has one row for the widget (on Android `QUOTES_ROW`, the
  coins it shows); OK opens its own list: the widget on or off, then one row per coin (`SettingsView.QUOTES`, and
  `settingsPage === 'quotes'` in web/home.js).
- Trakt (`Trakt`) needs the person's own API app: `trakt_client_id` (the Client ID only: device code
  with PKCE, so no secret is built in). Until they sign in on the Picks screen, nothing talks to `api.trakt.tv`. The
  tokens stay in `:home`'s private `trakt` preferences, are never logged and never follow a redirect, and only `:home`
  uses them (`Trakt.available()`): on Android 11 to 12L the screensaver's main process has no Trakt, and the saved list
  keeps the account it was made with (`traktStamp`, 0 there), so `:home` fetches again when it finds one made without.
  On LG and Samsung it's `web/trakt.js` (the row is in Home Settings; `web/sha256.js` makes the PKCE hash), read only
  too, with `Recs.now`'s mix in data.js and the same `last_activities` check every 10 minutes: the tokens in
  localStorage `fmtv.trakt`, one renewal at a time (a refresh token sent twice signs the TV out), kept when Trakt
  doesn't answer. A code nobody typed ends the sign-in after its 10 minutes, as on Android (asking for a new one by
  itself kept calling Trakt every 5 s on a TV left there), and how a sign-in ended is a toast (wider than the row).
  Since July 2026 Trakt's sync lists come in pages (100 unless asked, 250 at most, fewer when it decides,
  trakt/trakt-api#775): `getAll` reads up to `X-Pagination-Page-Count`. A page can't turn redirects off as
  `Trakt.open()` does. `tests/WebTraktTest.js` runs all of it against a stand-in. Signed in on one 2023 Samsung
  (Tizen 9.0); no LG has yet, and no TV has renewed a token.
- On-screen text: `Ui.tr("English")`, translated from `app/assets/i18n/<lang>.json` (keyed by the English; one
  HashMap lookup, English when a language lacks it). Text built at runtime is a pattern: `Ui.trf("{n} min ago", "n", 12)`,
  never concatenated words. A key `"context|Text"` is the same English where a language may need another word
  (`"unit|Automatic"`, `"format|h:mm"` holds a SimpleDateFormat pattern). A count with a word is
  `Ui.plural("plural|one:{n} season|other:{n} seasons", n)`: each catalogue gives one form per CLDR plural category of
  its language (`one`/`few`/`many`/`other` in Russian, Ukrainian, Polish; only `other` in Japanese, Chinese…), and
  ICU's rules pick one. Portuguese, Spanish, German, Russian, Thai and Turkish are hand translations: the reference, edited by hand,
  never replaced with machine ones (`--fill` leaves them alone unless `--lang` names one). Dates and numbers use
  `Ui.locale()`. Text
  drawn every frame is cached and made again when `Ui.generation` changes. After changing text, run
  `python3 tools/translate.py`: it rebuilds `en.json` from the code and lists what each language lacks; translate those
  in every catalogue (or `--fill` with `ANTHROPIC_API_KEY`, which sends only the strings), and keep placeholders as they
  are. Run `python3 tools/translate.py --check` to validate all catalogues without writing files.
  Right to left: the web app (LG, Samsung) mirrors for Arabic (`I18N.rtl`; home.js places things with `startAt`/`endAt`
  from the start edge and swaps ← → where the layout runs; home.css's `.rtl` rules mirror the rest), and `I18N.digits`
  writes ٠-٩ in Arabic. The Android app isn't mirrored yet, so `Ui.languages()` leaves the right-to-left catalogues
  out (`Ui.RTL`): Arabic isn't in its list, and "auto" on an Arabic TV stays in English; `ar.json` still ships for the
  web app and is checked like the others. CJK, Devanagari and Arabic use the system font.
  Comments in English, short, only where the why isn't obvious.
- Settings come from `config.properties` through the generated `out/gen/io/freemytv/Config.java` (never edit that).
  Built with `--generic`, the place values are empty and `Place` fills them from the TV's time zone
  (`app/assets/zones.json`, written by `tools/make_zones.py` with `web/zones.js`).
  What the person changes on the TV (`Prefs`: Home Settings, Shelf, Remote Buttons, Sleep Timer) wins over those first values.
  On LG and Samsung, *Top of the screen* has only *Picks* and *Clock* (`Prefs.topClock`, #89; shown while there are picks
  to hide): `renderCards` in home.js then draws none, and `tabsOn()` says whether the tabs can take the focus.
  Home Settings' *Dark from* and *Dark until* rows exist only with the Schedule theme: the `*_ROW` constants are the full
  list's numbers, `full()` and `shownRow()` convert from and to the rows on screen (`keyRow()`, `updatesRow()` and the
  focus are always the shown ones).
- `ImmichPhotos` (with `immich_server` and the key sent to that TV; without the key My Photos is unchanged): every 6
  hours, on the home screen's resume, a random choice from the server (`POST /api/search/random`, or one album,
  `Prefs.photoSource`) is downloaded one photo at a time into `Photos.privateInbox` and imported right away, so at most
  one original is on disk (Immich's preview instead on low-RAM and 720p TVs). Nothing goes before something new came:
  at `Photos.MAX` the oldest of Immich's make room (`-immich.jpg` names), a new source's photos replace the previous
  one's as they arrive, and `tools/photos.py`'s are never touched. Redirects are never followed (`x-api-key` would go
  along to another host).
- *My Photos* (`PhotosActivity`, in `:home`: Home Settings > My Photos > OK, unless an Immich server is set up) is the
  grid of imported photos. Its choices (the order, the ones left out of the screensaver, the one picked for the home
  screen, seconds per photo, shuffled) are `photos/choices.txt`, beside the photos, written whole and renamed into
  place: the folder's time moves, so `Photos.files()` reads it again in the screensaver's own process too (Android 11
  to 12L). A name that's no longer a file counts for nothing. The home screen shows a photo only where its top is the
  clock (*Clock*, or the picks without a TMDB key: `Photos.homeShows`), and `Photos.backdrop` drops a build that's no longer the one wanted.
- *Import photos* (the first button of My Photos' row, `PhotoPage`): after an explanation and OK, a page on the TV for
  the phone, behind a QR code, as `KeyPage`'s: plain HTTP on `KeyPage.lanAddress` only, a port the system picks, a random
  token in the path, open only while the code shows (the screen's `onStop` finishes it, and `onDestroy` closes the page)
  and 30 minutes at most. The page (in the TV's language) has the phone shrink each photo to 2400 px JPEG with a canvas
  and POST it; the TV takes JPEG only (FF D8 first), 20 MB at most, three requests at a time, and refuses one past
  `Photos.MAX` counting those still waiting. Each is written hidden (`.phone-….part`) into `Photos.privateInbox`, named
  `phone-….jpg` once whole, and imported at once as `tools/photos.py`'s are (never made room for by Immich's).
  Nothing may escape its threads (`:home`'s watchdog). It talks to nothing outside the home network.
- Plain HTTP only to the user's own network: `build.sh` reads every server setting with `lan_server <key>` (now
  `immich_server`), which refuses an `http://` address that isn't private (10/8, 172.16/12, 192.168/16, `.local`,
  `.lan`, `.home.arpa`, a one-word name) and lists its host in the generated `network_security_config.xml`, the one
  place cleartext is allowed. A new feature that talks to a server on the user's network goes through it too.
- Keys that open the user's own servers (the Immich key) stay out of the APK, which any app on the TV can read:
  `tools/send_key.py` writes one over adb to `Secrets` (`content://io.freemytv.secrets/<name>`, only adb's shell may,
  only the names in `Secrets.NAMES`) into the app's private files, and `Secrets.get` reads it. `content query`
  answers present and when, never the value, so the tool can tell it arrived; adb's `content write` needs
  Android 9. A new feature with such a
  key adds its name there and to the tool.
- Android 8 and 9 have no `cmd role`, and with Free My TV installed beside the stock launcher and no default home, HOME
  answers with the chooser, so the switch takes `stockHome` instead (Original's pick: never where launcherx is installed, nor
  while an earlier switch's work is still off, after a reinstall), without timing its Home button. The boot check does
  the same for a TV switched earlier, only for Google's `tvlauncher`, since it runs by itself (#453: `tvrecommendations`
  started tvlauncher at wakes on a Philips TPM171E). `Capabilities.screensaver` (`stay_on_while_plugged_in` and the
  framework's `config_dreamsSupported`, each read once; `SaverRule` says which) says whether
  Android can start ours at all: that Philips stays awake and runs its own from its system UI, burn-in protection that must
  not be turned off or raced (#451), and a CVTE HQS32NKHM's firmware has screensavers off for every app (#588: `dumpsys
  power` says `mDreamsSupportedConfig=false`; a name that doesn't resolve counts as supported). The switch's texts leave
  the screensaver out there, and its rows are Unavailable, each with its own reason. Free My TV never patches a firmware.
- *Export settings* and *Import settings* (Home Settings, `Backup`; Google TV and Android TV only): the choices in
  `Prefs` as `freemytv-settings.json` in the app's external folder, carried by `tools/settings.py <IP> pull|push` (an
  uninstall deletes that folder; where adb can't open it, through `BackupFile`, shell only). `BackupRules` names every
  setting the file may carry and its good values, and nothing else is written or read: never a key or token, the Now
  Playing and Home Assistant switches, the Live TV button's and At power-on's input ids or a running sleep timer. A new choice in `Prefs`
  goes there, or stays out on purpose. Import makes the TV match the file, takes Remote Buttons only from the same
  remote (`sameRemote`: the same code is another button on another brand), and then does what each row does after a
  change (`SettingsActivity.importSettings`). Export also names what a build takes from `config.properties`.
- Settings rows that need something this TV lacks stay, dimmed as *Unavailable*: `SettingsActivity.need` names what a
  row needs, `Capabilities.missing` says why it's missing (once per screen), and OK on the row shows it in a toast.
  Choosing a mode with USB and wireless debugging both off and the ADB port closed (`Adb.listening`: the
  `service.adb.tcp.port` one, then 5555; off the UI thread) offers Developer options instead of a switch that can only
  fail (About, "press Build seven times", where none opens). Never on Fire TV, whose switch needs no ADB.
- The remote's app buttons (`RemoteKeys`, `RemoteKeyService`) use each brand's key codes: they run only on TCL,
  Vestel, KTC (NextStar), Sony, Xiaomi, Hisense and Philips' Google TV TVs, the JVC G24, Formovie projectors,
  Chromecast with Google TV (Sabrina, YouTube only), the Google TV Streamer and onn streamers; the service is on only
  in Free My TV mode, and *Original* takes it out of the enabled accessibility
  services. The system waits for the service on every key, so it lives alone in the `:keys` process: what it reads is
  in `remote-keys.txt` (`Prefs.keyApp`), never in SharedPreferences, and `onKeyEvent` does no heavy work.
  Any button can be set to *Sleep Timer* (`Prefs.SLEEP_TIMER`, #401): the press is only sent to `SleepKey`, a receiver
  in `:home`, where the timer and its settings live, and each one is the next of `SleepSteps`' times (5, 10, 15, 30,
  60, 90 minutes, then off; a toast says so where the pill can't show).
  The Apps key reaches us two ways, and does the same on every brand: the system starts `HomeActivity` with
  `ACTION_ALL_APPS` (the manifest filter) where a stock home screen answered it, and `KEYCODE_ALL_APPS` is taken in
  `HomeActivity.dispatchKeyEvent` unless the key has a row in Remote Buttons on this TV (Hisense).
  `HomeView.showAllApps` opens the sheet, or closes it on a second press, ignoring the same press delivered twice within
  400 ms. Neither reaches us where the system aims `ACTION_ALL_APPS` at `com.android.tv.settings` and keeps the key (a
  Mi Stick, #414; a TCL on Google TV 14: `START {act=android.intent.action.ALL_APPS pkg=com.android.tv.settings}`
  fails with -91 and the window never sees 284).
  The service is also off while every button is *Nothing* (not on Hisense, for the Input key), and always on TCL's
  Android 11 (`RemoteKeys.FILTER_SAFE`): there any key filter makes the TV act on a volume key twice (one press moves
  2 steps and a held key gets stuck, #325; turning off only our service fixed it), so the buttons work only where they
  reach our home screen's window.
  A held Volume key moves one step with the filter on (#543: TCL's Google TV 14, a 55C805 and an 85C8K; a Xiaomi
  MiTV-MOOQ1 on Android 10 reports the same): Android asks the window manager about Volume up and down from inside the
  filter (`KeyboardInterceptor.getEventDelay`), a TV's changes the volume there and keeps the key, so the service never
  sees it (`onKeyEvent` gets HOME and the app buttons, not VOLUME_UP) and the input dispatcher, which repeats held keys,
  doesn't either. A remote whose driver repeats by itself (`getevent -l` shows REPEAT lines) keeps moving: each one is a
  new press. With the service off the system repeats (a step every 0.1 s after 0.4 s). On TCL's Android 14 and newer,
  `HomeMode.volumeWatch` runs `VolumeWatch`'s loop in adb's shell (`freemytv-volume`, its own session, started and
  stopped like the Hikeen `wakeWatch`): it reads `getevent -l` and, 0.4 s after a Volume key goes down (the system's
  delay), sends it with `input keyevent` (0.05 s each, through the window manager, so HDMI-CEC follows; `cmd
  media_session volume --adj` does nothing there) until the key-up, another key, getevent's end or 60 steps. It adds
  nothing for a remote that sent REPEAT, nor while the key service isn't enabled (two repeats would double the speed).
  Another brand joins `VOLUME_TV` once someone holds the key on that TV with the loop running; `adb shell input` skips
  the filter, so it tests nothing. `tools/test-volume.sh` (run by `tools/check.sh`) plays key events to the loop.
  Vestel (F&U and other store brands; MediaTek, Android TV 14 tested) maps its Netflix button to `KEYCODE_STEM_1`, a
  global key (`dumpsys window policy` lists them) that the key filter sees first, and its YouTube button to
  `KEYCODE_TV_INPUT_COMPOSITE_1` (scan code 484), another global key, for MediaTek's hot-key receiver, which opens
  YouTube on the key's release; its Prime Video and Google Play buttons are `KEYCODE_TV_INPUT_COMPONENT_1` (scan code
  240) and `_2` (376) for the same receiver. That receiver stays on, so all three are left to it ("Vestel default")
  until an app is picked: one remote was read, and nothing changes on another Vestel-made TV. The stock lists needed
  no Vestel entries.
  KTC (NextStar; MediaTek, Google TV 14 tested) maps its Tabii button to `KEYCODE_BUTTON_8`, also a global key, which
  KTC's own hot-key receiver would open Tabii with; its Netflix, YouTube and Prime Video buttons stay with the system.
  Sony (BRAVIA VH22, Android TV 12 tested) sends `KEYCODE_BUTTON_9` for its BRAVIA CORE, Disney+, Prime Video,
  YouTube and Crunchyroll buttons, `KEYCODE_BUTTON_4` for Netflix and `KEYCODE_BUTTON_8` for the Google Play button of
  older remotes (BRAVIA 4K UR3, Android 10 tested), global keys for `com.sony.dtv.sonyvendorservice`;
  only the scan code tells them apart, so `Prefs` keys them as `SONY_KEY` + scan code. "Sony default" (empty) leaves
  the key to the TV. The BRAVIA VU31's remote (Realtek, Google TV 14, #395) sends `BUTTON_4` with scan code 758 for
  Netflix, `BUTTON_2` (652) for Prime Video, `BUTTON_15` (653) for YouTube and key code 3004 for SonyLIV; `Prefs.sonyKey`
  puts the first three on the same rows. There the TV hands the buttons to launcherx, so with it off "Sony default" does
  nothing: on a Sony with launcherx installed (`Prefs.sonyGoogleTv`) the buttons default to their apps. Another remote's
  codes go in `sonyKey` the same way, as long as they don't clash with a known one. The BRAVIA 8 II (K-65XR8M2,
  `BRAVIA_AE2_EU`, MediaTek, Google TV 14; remote `SONY TV VRC 001`) sends `KEYCODE_VIDEO_APP_1` to `_8` instead, with
  the same scan codes (583 Netflix, 485 YouTube), so `RemoteKeys` maps those through `sonyKey` too. Its gear sends
  `KEYCODE_NOTIFICATION`, which SystemUI turns into launcherx's dashboard panel ("Could not resolve activityInfo for
  intent android.app.action.TOGGLE_NOTIFICATION_HANDLER_PANEL" with launcherx off): `Prefs.KEY_SONY_SETTINGS` opens TV
  Settings by default on a Sony with launcherx installed. Sony ships its own Apple TV build,
  `com.apple.atve.sony.appletv`.
  Xiaomi projectors made by Formovie (Fengmi; L1, MediaTek, Google TV 14 tested) send the same `KEYCODE_STEM_1` for
  Netflix (`RemoteKeys.STEM_NETFLIX`); their YouTube button goes to MediaTek's `GlobalKeyReceiver` and stays with the system.
  Some Xiaomi TVs (MiTV-MSSP3, MediaTek, Android TV 9 tested) have no Home button on the remote (`RemoteKeys.XIAOMI`
  matches only the TVs, `MiTV-M…` models, not the Mi Box or Mi TV Stick): the Mi button sends
  `KEYCODE_BUTTON_4`, a global key that `com.xiaomi.android.tvsetup.partnercustomizer`'s `GlobalKeyReceiver` turns into
  PatchWall (`com.mitv.tvhome.atv`), never the home activity, so without the service there is no way back to Free My
  TV, and PatchWall's All Apps opens the disabled `tvlauncher`. `Prefs.KEY_MI` opens our home screen by default
  ("Xiaomi default", empty, leaves it to PatchWall). Leave PatchWall on: it also shows the TV's input picker.
  Xiaomi TVs with a Home button (MiTV-MOOR0, MediaTek, Android TV 11 tested) send `KEYCODE_BUTTON_3` for YouTube, a
  global key for the stock home screen (`launcherx`) that Free My TV turns off, and `KEYCODE_BUTTON_5` for PatchWall,
  a global key for the same `partnercustomizer` receiver: both are ours (`Prefs.KEY_XIAOMI_PATCHWALL` is left to the
  TV until an app is picked). Netflix (`BUTTON_6`) stays with the system. Their remote sends one press as a burst of 5
  to 8: `RemoteKeys` opens the app once (Xiaomi only).
  Xiaomi TVs sold in Russia (MiTV-MOOQ1, MediaTek, Android TV 11 tested) send `KEYCODE_BUTTON_13` for Okko, `_1` for
  VK, `_16` for Rutube, `_11` for KION, `_10` for Wink and `_12` for IVI, global keys for Xiaomi's hot-key receiver
  (`com.xiaomi.android.tvsetup.partnercustomizer`, its log: "dealWithHotkey keycode:199"). "Xiaomi default" (empty)
  leaves the key to the TV.
  The MiTV-AFKR0 (Amlogic, Android TV 11 tested; device `jaws`) has a Home button and a remote marked "Mi TV+",
  Netflix, Prime Video and YouTube: `RemoteKeys.XIAOMI_AFKR0` lists those four, as `BUTTON_5` (the PatchWall one,
  left to PatchWall until an app is picked), `BUTTON_6`, `BUTTON_7` and `BUTTON_16` (not `BUTTON_3` as above; this
  remote has no Rutube button to clash with it). Netflix, Prime Video and YouTube open their apps unless picked, and
  its presses come one at a time, so no burst. `getevent` shows its presses on the remote's consumer-control interface,
  with codes that keylayout leaves unmapped (`KEY_VIDEOPHONE` for Netflix); what the framework dispatches comes from
  its keyboard interface (`key 416 BUTTON_6`), so read key codes from `adb logcat -s FreeMyTV` ("remote key 193 -> …").
  The MiTV-AXSO2 (Amlogic `txlx`, Android TV 11, India; its home screen is `tvlauncher`, not `launcherx`) has a Home
  button, and `dumpsys window policy` hands `BUTTON_2` to `_7` and `_15` to that same receiver, which stays on, so its
  app buttons keep working without the service. Only its PatchWall button is listed (`RemoteKeys.XIAOMI_PATCHWALL_ONLY`,
  by model name): Linux key 400 (`KEY_YELLOW`, `Vendor_2717_Product_32b9.kl`) → `BUTTON_5`, left to the TV until an
  app is picked. Its other buttons' codes weren't matched to the remote, so none of them is ours.
  Hisense (Q6N, MediaTek, Android TV 12 tested) sends `295` for Prime Video, `KEYCODE_BUTTON_3` for YouTube,
  `KEYCODE_ALL_APPS` for its All Apps (3×3) button, `KEYCODE_NOTIFICATION` for the gear and `KEYCODE_PROFILE_SWITCH`
  for the profile button, all global keys for Google TV's home app (`launcherx`), which Free My TV mode turns off, and
  `607` for Disney+: without the service they do nothing. Netflix (`KEYCODE_STEM_1`) stays with the system. The gear
  opens TV Settings and All Apps opens our own sheet (`Prefs.ALL_APPS`, `HomeActivity.EXTRA_ALL_APPS`); the profile
  button has nothing to open without `launcherx`. Its Input key (`KEYCODE_TV_INPUT`) becomes VIEW_INPUTS in the firmware
  (`HisensePhoneWindowHelper`), answered only by the stock home screen's inputs panel (#494): while nothing resolves it,
  the service opens our drawer on the first input (`HomeActivity.EXTRA_INPUTS`). Only on Hisense, since another
  firmware could open its own panel another way. Hisense keeps only error logs: `adb shell setprop log.tag.FreeMyTV I`
  before reading `adb logcat -s FreeMyTV`.
  Philips' Google TV models (`RemoteKeys.PHILIPS_GTV`: Android 13 and newer, by brand, maker or model name; a 65OLED910,
  `Philips Google TV TA5`, Android 14, gave the codes, #437, and no one has run it yet) send TP Vision's own numbers: 811
  Settings, 816 apps, `GUIDE`, 475 Netflix, 781 YouTube, 788 Prime Video. A 32PHG6918 (MStar IR receiver,
  `Vendor_3697_Product_0001.kl`, Android 14; its owner ran it in a build of their own) sends Android's codes for the
  same six: `NOTIFICATION`, `ALL_APPS`, `GUIDE`, `STEM_1`, `BUTTON_3` and 206, which `PhilipsRemote.row` puts on the
  same rows (`tools/test-remote.sh`). Its `user` build shows nothing in `adb logcat` and won't let adb read the key
  layout; `getevent -l` there gives Linux codes, not Android's. `org.droidtv.GlobalKey` hands Settings to
  launcherx's dashboard, off in our mode, so it opens TV Settings by default, and the apps button our All Apps; the
  app buttons keep working through that receiver until an app is picked (*Philips default*). A TA7 (Android 14, #522)
  sends its Menu button as a plain `KEYCODE_MENU` (scan 139): `HomeView` opens TV Settings with it on our home screen
  only (never in the key service, so Menu in other apps is theirs).
  TCL's Settings button sends `KEYCODE_NOTIFICATION`, which only Google TV's home app (launcherx, off in our mode)
  answers with its quick settings panel. On TCL's Android 11 the RC902V remote's is Linux key 233, which TCL's
  `Generic.kl` makes its own 4077 (`TCL_SET`, #351): `RemoteKeys.KEY_SETTINGS_TCL` reads it as the same row (#552; not
  yet run on that TV). It is a *Remote Buttons* row (`Prefs.KEY_TCL_SETTINGS`) whose default is TV
  Settings (`com.android.tv.settings`, as #289 does from the home screen); its choice `Prefs.QUICK_PANEL` makes
  `RemoteKeys` open `QuickPanelActivity`, and *Nothing* leaves the key alone (`HomeView` too, as for Hisense). On TCL's
  Android 11 the key service is off (#325), so there the row works on the home screen only. The panel is our own, over
  what's playing (a window on the left, drawn as glass since TVs turn window blur off), whose tiles open the TV's own screens
  (TCL's Picture and Sound panels through `DISPLAY_SETTINGS` and `VIEW_SOUND_SETTINGS`; TCL Google TV 14 tested). On
  Philips, Network asks for `com.android.tv.settings`'s `NetworkActivity` by name first: `WIFI_SETTINGS` opened the
  whole settings on the 32PHG6918.
  The TV button of TCL's `BT_RC813A_B4` remote (a C7L, which reports the model `Smart TV Pro`, Google TV 14) and
  `BT_RC833_U1` (a 55C805), both Bluetooth 0417:0304, sends TCL's own key 4001 (HID usage 0x000c005b, scan code 240).
  In *Original* launcherx answers it by sending `app://com.tcl.tv/epg` to `com.tcl.player.TVActivity`, and TCL's TV app
  tunes the antenna and opens its guide; with launcherx off, TCL's `GlobalKeyService` logs `startEpg` and nothing
  opens. `RemoteKeys.openTclTv` sends the same intent for those remotes only (`TclRemote`, #512; live TV when it can't
  be started), on a thread of its own, with no row in Remote Buttons, in every app (from HDMI it goes to the antenna
  with the guide open, as in *Original*; run on the C7L only). It doesn't follow *Live TV button*, since `:keys` reads
  no settings: a TV with a set-top box on HDMI and no antenna gets an empty guide. It needs the key service: on a
  43S5K (Google TV 14) 4001 is a global key for MediaTek's hot-key receiver (`com.mediatek.tv.service`, #440), and a
  global key never reaches our window, so with the service off (TCL's Android 11, every button on *Nothing*) expect
  nothing.
  TCL's BeyondTV (Android 9, Realtek RTD2851, build `PPR1.180610.011`) sends each remote key through
  `com.tcl.keycustomfunctionservice` (`KeyMultipleService`). This service injects the key again (the log shows
  `deviceId=-1`). The key service is on and runs in `:keys`, but it does not receive these keys. Thus Remote Buttons
  work only when our home screen window has the focus. The system also handles Netflix (4062) and TCL Channel (4020)
  as global keys (`GlobalKeyManager handleGlobalKey`; 4020 goes to the receiver of `com.realtek.tv.settings`). Thus
  the TV also does its own action: on the home screen, a Netflix button set to a different choice did that choice, and
  Netflix also opened.
  Chromecast with Google TV (Sabrina, Android 14; device `sabrina`, remote 18d1:9450) sends scan usage `0x000c0077`
  for YouTube and `0x000c0078` for Netflix. The public `Vendor_18d1_Product_9450.kl` maps these to BUTTON_3 and
  BUTTON_4; a read-only `getevent` capture on this TV confirmed both scan usages. User testing confirmed Netflix
  continues through Google's handler while YouTube does not; launcherx owns YouTube and is off in Free My TV mode.
  Only YouTube is ours: `SabrinaRemote` matches the exact device/model and `RemoteKeys.onKey` also checks the physical
  remote's vendor/product before opening the selected app (YouTube by default). Netflix and all other buttons stay
  with Android.
  The Google TV Streamer (`RemoteKeys.GOOGLE_STREAMER`: model `Google TV Streamer`, device `kirkwood`, Android 14
  tested) maps YouTube to `BUTTON_3`, Netflix to `BUTTON_4` and its custom star button to `MACRO_1` (313, API 34), from
  `Vendor_18d1_Product_9451.kl`. YouTube and the star go to launcherx; Netflix goes to chromecastservice. The model
  check excludes Chromecasts and other Google devices. YouTube opens YouTube initially; Netflix and the star stay
  with Google until an app is picked. An empty choice (*Google default*) passes the key through, so YouTube and the
  star may do nothing with launcherx off. All three can also open Free My TV's All Apps; there is no separate
  long-press mapping. Home, Back, voice, power and volume stay with the system.
  onn streamers (`RemoteKeys.ONN`, by brand; the onn 4K Pro, `onn. Streaming Device 4K pro`, device `SNA`, Amlogic,
  Google TV 14 tested) read their remote through `Vendor_0957_Product_0031.kl`: YouTube is HID usage 0x77 (`BUTTON_3`,
  for launcherx), Netflix 0x78 (`BUTTON_4`), Disney+ 0x79 (`BUTTON_9`) and Paramount+ 0x7A (`BUTTON_10`), the last three
  for the box's own receivers (`com.droidlogic`, `com.gretzky.GlobalKey`), which stay on. Free TV is 0x187,
  `FEATURED_APP_1` (297; public only since API 33, so a number in the code), also launcherx's. With launcherx off,
  YouTube and Free TV do nothing, so YouTube opens YouTube by default and Free TV waits for a pick; *onn default*
  (empty) leaves the others to the box. Each can also open Free My TV's home screen or All Apps. Only that remote
  (vendor 0957, product 0031) is ours: `RemoteKeys.onKey` checks it as it does Sabrina's, so another onn model's remote
  stays with the box until its codes are read. `getevent -l` on the remote's device shows each press's usage
  (`MSC_SCAN`).
  The JVC G24 (Skyworth, Android 11 tested; `RemoteKeys.JVC_SKYWORTH`, by model name and Android version) sends its
  Inputs button as `KEYCODE_BUTTON_16` with scan code 383 (Bluetooth) or 79 (IR), or as `BUTTON_14` with 240, and its
  gear as `KEYCODE_NOTIFICATION` (`SkyworthRemote`; `BUTTON_16` with other scan codes is its app buttons, which stay
  with the system). In Free My TV mode the Inputs button's vendor receiver crashes on Google TV's disabled provider and
  the gear asks for Google TV's disabled panel, so Inputs opens `com.smartdevice.dailyshortcut` directly
  (`Prefs.TV_SHORTCUTS`) and the gear our own small Quick Settings panel (`QuickSettingsActivity`). Leaving Google TV's
  home app on is no way around it there: its Home priority wins over ours. `tools/test-remote.sh` (run by
  `tools/check.sh`) checks which TVs and keys match.
  Haier's Google TV models (`RemoteKeys.HAIER`, by brand; a MatrixTV EE, MediaTek `merak`, Google TV 14 tested) send
  the gear as `KEYCODE_NOTIFICATION` (HID usage `0x0c009f`). `TvNotificationPanel` turns it into
  `TOGGLE_NOTIFICATION_HANDLER_PANEL`, which only launcherx answers: in Free My TV mode the log shows "Not launching
  notification handler activity" and nothing opens, so on an HDMI input the picture settings were out of reach. Its
  row (`Prefs.KEY_HAIER_SETTINGS`) opens `QuickPanelActivity` by default, whose Display tile (`DISPLAY_SETTINGS`) is
  MediaTek's `com.mediatek.tv.settings/.displayandsound.picture.PictureActivity` there; TV Settings and *Nothing* are
  the other choices. Haier's own launcher (`com.haier.launcher.haiermatrix`) is off on that TV from its setup wizard
  (`lastDisabledCaller: com.mediatek.tv.oneworld.wizardkt`), not from us.
  `adb shell input keyevent` doesn't test any of these: injected keys skip the accessibility key filter.
- *Background blur* (Home Settings, `Prefs.blur()`: low, medium as it always was, high) is for a pick's photo only: on
  Android the box radius of its 192×108 frost (`Backdrop.BLUR_RADIUS`; the background is that frost, so the veil and
  the text's contrast don't change, and `Recs.setBlur` builds the backdrops again), on LG and Samsung the size of the
  canvas the photo is stretched from (96, 48 or 24 wide). Your own photo's background and the drawer over it don't follow it.
- Recent Apps (`RecentApps`, over a 96×54 `ScreenBlur` copy of the window) is off by default: *Home Settings* →
  *Recent Apps* (`Prefs.recents()`: `off`, `drawer`, `home`) adds the drawer shortcut and the app-switch key, and `home`
  also two Home presses within 700 ms (`HomeActivity.onNewIntent`; not offered on Xiaomi TVs, whose remote sends one
  press as a burst); Top Buttons can add it on its own. Only while it's open, it reads the list through the TV's ADB
  (`dumpsys activity recents`, `ps -A -o NAME`), and ▲ runs `am force-stop`.
  A card may be closed only where `HomeMode.mayStop` allows it (`mayTurnOff`, plus Amazon's streaming apps) and the app holds neither an enabled accessibility
  service (Android turns a force-stopped app's service off for good) nor the current keyboard, and only if
  `HomeMode.neededByTv` doesn't keep it (the TV's inputs and the remote's Input key, as before a switch). Its loads carry a
  generation (only the newest answers) and catch every exception: `:home`'s watchdog counts a crash there. It draws
  only while something moves, hides the layers under it once it covers the screen, and TalkBack reads its cards
  (`RECENT_CARDS`) instead of the home screen. Once closed (`isOpen()`), while it fades out, the keys and TalkBack are
  the home screen's again.
- Home Assistant buttons (`HomeAssistant`): `home_assistant_url` and `_entities` in `config.properties` go into the build
  (`Config.HOME_ASSISTANT`: only then does Home Settings have its *Home Assistant* row, off by default). The token never
  does (any app can read an installed APK, and a token reaches every service): it's theirs and secret, like `tmdb_key`,
  and they send it themselves with `python3 tools/send_key.py <IP> home_assistant_token` (`Secrets`, as the Immich key;
  it checks the token with the server and lists what each entity becomes first; don't ask for it in the chat). Until
  it's there the row shows Unavailable (`Capabilities.NEED_HOME_ASSISTANT`). On, the entities are a
  third group of tiles in the bottom drawer (`HomeApps.HOME_ASSISTANT`), read when it opens and every 30 s while it's
  open, and OK calls their service (`/api/services`). Only `HomeAssistant.DOMAINS`, at most 8: locks and alarms are
  never offered, and covers only of `HomeAssistant.SAFE_COVERS` (awning, blind, curtain, shade, shutter; not garage
  doors, gates, doors or a cover with no class), once its class is read. The UI thread never reads the token file
  (`itemsNow`, `onNow`). Redirects aren't followed. The address goes through `lan_server` in `build.sh`: plain HTTP
  only to the local network.
- Folders in All Apps (*Home Settings*, `Prefs.appFolders()`, off by default; Google TV and Android TV only): off,
  holding OK on an app in All Apps puts it on the shelf or takes it off, as always. On, it opens
  `HomeView.showAppMenu` (the shelf, new folder, move, take out; rename or delete on a folder): Android's dialogs, as
  in Settings, one at a time and closed when the home screen pauses. `Folders` works on the lists (pure:
  `tests/FoldersTest.java`), `Prefs.folders()` keeps them as JSON, saved without a new `Prefs.version` (the home
  screen would start over), and `HomeApps.groupFolders` turns the app list into folder tiles (kind `FOLDER`) plus the
  apps in none. They exist only in All Apps; the shelf and the picks use the packages.
- App options (`AppActions`; Google TV and Android TV, the ADB ones only where `Capabilities.adb`): *Home Settings* →
  *App options* (`Prefs.appOptions`: `off`, the default, `apps` or `all`). Off, holding OK does what it always did; on,
  it opens the app's menu in All Apps (with Folders in All Apps off too), and with `all` on the shelf too, where the
  menu also has Move and Take off the shelf (else the hold lifts the app to move). *Force stop* (`am force-stop`)
  and *Clear cache* (`pm clear --cache-only` on Android 14+, before it `CacheTool`, run as the shell with `app_process` as `BtTool` is, calling
  `deleteApplicationCacheFiles`) follow `HomeMode.mayStop`; *Clear data…* (`pm clear`) only for apps the person
  installed (never a system app or an updated one), after an in-app dialog with Cancel focused. Stop and clear data
  refuse, as Recent Apps does, an enabled accessibility service's app, the keyboard and what `neededByTv` keeps;
  clear data also refuses an app in `HomeMode.wifiOwners` (or any app while the Wi-Fi service doesn't answer). Each
  runs on its own thread and ends in a toast. *Uninstall…* needs no ADB (any mode, Fire TV too): `ACTION_DELETE` to
  Android's own confirmation, with `REQUEST_DELETE_PACKAGES`, only for apps the person installed (not an updated
  preinstalled app, where it would offer to remove the updates) and never ourselves (`AppActions.mayUninstall`).
  Where nothing but the shelf is on offer, the hold still toggles the shelf at once.
- What's playing (`NowPlaying`) comes from the apps' media sessions, which Android hands only to an allowed notification
  listener. A listener could read every notification, so ours follows Home Settings' *Now Playing widget* (off by
  default): turning it on allows it through ADB (`HomeMode.nowPlayingAccess`, `cmd notification allow_listener`; the
  `enabled_notification_listeners` setting grants nothing since Android 8) and proves it took (`Capabilities.LISTENER`,
  else the row shows Unavailable); turning it off, *Original* and the watchdog's revert take it back. The switch to
  Free My TV mode allows nothing. `HomeMode` sets it, under the `RUN` lock, to what the widget says at that moment (so
  quick toggles and a revert can't cross), `verifyNow` does the same after a boot or an update, and a screen that finds
  it on but not allowed asks once.
  It unbinds itself as soon as it connects (the permission is all it's for), and the home screen and the screensaver
  watch the sessions only while they show. The line is cut to fit when the title changes, never while drawing; the
  home screen's bars bounce again only for a new title (`Watch.title`), and TalkBack announces it then.
- The drawer's inputs are the person's to choose (#488, #497): *Inputs* (Settings on Google TV and Android TV, Home
  Settings on LG and Samsung, where it took the place of the *Live TV* switch and carries it over) is the Shelf's
  editor over Live TV and the HDMI ports: OK shows or hides one, ← → move it (`Prefs.inputsOrder`/`inputsHidden` on both
  sides, `VisibleOrder` on Android). Never by signal; until it's used, everything shows in the TV's order; a port
  that turns up later joins at the end, and one that's gone keeps its place. The quick panel follows it, and with no
  input at all the row is Unavailable. *Home Settings* → *Live TV button* (`Prefs.liveButton`, #422, #503) is separate:
  what the first top button opens, Live TV or an HDMI input, even one hidden from the drawer. On Samsung it also offers
  Samsung TV Plus where the TV has `HEPsqFNie0.tvplusstandalone` (`TV.tvPlus`, #516; a 2023 QN55Q60C, Tizen 9.0, the
  one TV it was tried on): Smart Hub's own `com.samsung.tv.tvPlusDeeplinker` answers launch with success and shows
  nothing, and `com.samsung.tv.tvplus` refuses it. It's for a set with channels scanned and no aerial, where Live TV
  now tunes the antenna (#499) and shows "no signal". Kept on a TV without the app, the choice counts as Live TV
  (`boxKey`). Port 8001 knows none of the three ids, so the *Home button* doesn't come back from it.
  *Shelf* (Google TV and Android TV) lists those inputs after the apps, off until picked (#441): a picked one is saved
  in `Prefs.shelf` by its key ("live", "hdmi1"; `ShelfKeys`) and shows as its white icon and name on a dark card
  (`HomeApps.inputTile`). The TV's inputs are read for the shelf only while the saved list names one; then every
  reload compares them with what the shelf last read (`HomeApps.shelfInputsChanged`) and reads the shelf alone again
  when a name or an icon changed, which mostly happens while another app or the input itself is in front.
- *At power-on* (Home Settings, `Prefs.powerOn()`: `tv`, the default, `home`, `live` or `input`; #396, #346, #598) acts only after a
  full start, never on a wake from standby. `HomeActivity` keeps the uptime of the first time the home screen came up
  in this start (`HomeMode.noteHomeShown`, the file `home-shown` with `Settings.Global.BOOT_COUNT`). `live`: 10 s later,
  if no key reached our window and it's still in front, it opens what the Live TV button opens (`HomeApps.liveButton`: Live TV, or the HDMI input of *Live TV button*, whose name the row then shows). `input` is the same with an HDMI input of its own (`Prefs.powerOnInput`, the TV's
  input id, so it stays out of the settings file as the Live TV button's does; `HomeApps.powerOnItem`): no longer listed
  by the TV, the home screen stays. If the screen went off
  first (a TV that starts in standby after a power cut, as Android's quiescent boot does: a TCL Smart TV Pro
  reports `ro.boot.bootreason` `cold,quiescent`, #489), the 10 s count again
  when it comes on with our home screen in front; a key or Home before that cancels it, and each outcome is in the
  log (`at power-on: ...`). `home`: a `POWER_ON` job
  10 s after the home screen first comes up (`noteHomeShown`) and again 10 s after the boot broadcast (a Changhong got
  it at 96 s, #396; the later one takes over), each for up to a minute, sends the HOME intent through the TV's ADB
  when an app of `LIVE_TV_APPS` is in
  front and `dumpsys power`'s last user activity (`mLastUserActivityTime`; `lastUserActivityTime` per display group on
  Android 14) is still older than that uptime (a key moves it; a Changhong on
  MediaTek stamped it once at 23 s, Home came up at 26 s and its TV center took the screen at 27 s). An unreadable
  stamp counts as a key: nothing moves.
- *Status icons* (Home Settings, off by default): Wi-Fi or Ethernet, Bluetooth audio (A2DP and headset only: a
  Bluetooth remote is always connected) and a mounted removable drive. Nothing listens while the row is off; Android
  12+ asks for `BLUETOOTH_CONNECT` (*Nearby devices*) when it's turned on, and without it only that icon is missing.
- *Small clock* (Home Settings, off by default, `Prefs.cornerClock()`; #377, #508): the time at the far right of the top
  buttons' row while the picks or Continue Watching are on top, never beside the big clock. `HomeView` measures it at
  layout and on the minute, not while drawing, and the buttons move when its width changes (9:59 to 10:00); on LG and
  Samsung `placeButtons` in home.js does the same, and again once the font is in. On Google TV and Android TV the row
  has a second value, *On, with the weather* (`Prefs.cornerWeather()`, #605): the condition's symbol and the degrees
  before the time, measured with it (`smallClockWidth`), only while the weather widget is on and has data.
- The *Bluetooth* top button (`HomeApps.bluetoothScreens`) opens the first of the TV's own screens that answers. The
  last one, Android TV's `AddAccessoryActivity` (`CONNECT_INPUT`), only pairs a new device: the HY320 (Allwinner H713,
  Android 11, #643) answers nothing else. A new action there also goes in the manifest's `<queries>`.
- *Bluetooth audio* (Home Settings, off by default, #448): the paired speakers and headphones as a group of drawer
  tiles (`BluetoothAudio`, `HomeApps.BLUETOOTH`); OK connects or disconnects one. Connecting is a hidden call that needs
  `BLUETOOTH_PRIVILEGED`, which the shell has and the app doesn't, so `BtTool` (a `main()` in our own dex, nothing else
  of the app) runs through the TV's ADB: `CLASSPATH=<the APK> app_process /system/bin io.freemytv.BtTool list`, or
  `connect`/`disconnect <address>` (checked against a pattern first, and refused for a device that isn't paired). So
  Free My TV mode only, and Android 14 and newer (`BluetoothAudio.MIN_SDK`: up to 13 the A2DP proxy binds its service
  from the caller's Context, which the system refuses to a bare shell process; the row is Unavailable there). Tested on
  one TCL on Google TV 14. Each read starts a process: only while the drawer is open, every 10 s, a minute after one
  that failed, and one press at a time. No discovery, no pairing, A2DP only; names and addresses are never logged.
- The *Bluetooth* top button opens the TV's own Bluetooth screen (`HomeApps.bluetoothScreen`). Where there is none to
  open (Android TV 9: *Remotes & accessories* isn't exported) and on Android 8 to 11, it opens `BluetoothPanelActivity`
  instead (`BluetoothPanelActivity.available`, `Capabilities.NEED_BLUETOOTH_SCREEN`): the paired audio sets in the quick
  panel's glass, the one playing first, then the ones connected from there most recently (`bluetooth_recent`
  preferences, by address). OK connects through `BluetoothA2dp`'s hidden `connect` and `setActiveDevice`, which an
  ordinary app may call up to Android 11 with `BLUETOOTH_ADMIN` (from 12 they need a system permission), then lets the
  other connected sets go; OK on the connected one calls `disconnect`. A connect that gets no answer in 25 s, or ends
  disconnected, reads *Is it on and nearby?*. The last row opens Android TV's *Add accessory* (`CONNECT_INPUT`).
  Nothing is paired, unpaired or changed in settings, and nothing runs while the panel is closed. Tested on a Vu
  HiSmartTV A4 (Hisense board, Android TV 9).
- A mouse or an air mouse works on the home screen and in Settings (`onTouchEvent`, `onHoverEvent`,
  `onGenericMotionEvent`; the remote's keys never go through them): a click acts on what's drawn under the pointer, the
  wheel moves like the arrows, and hover moves the focus only when the pointer comes onto another item (a hand's nudge
  doesn't pull it back from the arrows) and never to one that would scroll its row (the next one would slide under the
  pointer).
- KitKing firmware on HiSilicon (Visio World VW40AQ3, board RV22T_E852, Android 9, reports itself as `MIBOX4`): the
  factory home screen (`com.kitking.geminiplusluancher`) is in `HomeMode.PROTECTED`, so the switch only makes ours the
  default and leaves it on (#513: 0 apps turned off, ours still the default after a restart, Original back and forth,
  on its owner's own 1.5 build). It's the chip #574 stopped at its logo on, and `ro.CVT_EN_COMMON_HOME_INTENT` is empty
  there, so `bootStalls` wouldn't refuse. No way to turn ADB on from its factory menu is confirmed.
- HY300 projectors (Hotack, Allwinner H713, Android 11 tested; the build claims to be an `askey`/`adt3`): the stock
  home screen and screensaver are `com.htc.htclauncherhighenglishd08`, which also carries an ad SDK (`com.zeasn.ad`).
  Keystone, zoom and projection mode live in `com.htc.htcsettings` (`action.htcsettings.prjsettings`), and the Miracast
  receiver is `com.softwinner.miracastReceiver/.Miracast`: `HomeApps.drawerShortcuts` adds both (kind `DEVICE`) where
  they resolve. Opening Miracast moves the Wi-Fi to Wi-Fi Direct: adb drops and asks to be allowed again. Nothing opens
  a passthrough input there; Allwinner's `com.softwinner.awlivetv` does, but always on HDMI 1 (the one real port of
  the three the board lists), so `inputs` keeps only HDMI 1.
  HY320 projectors (Allwinner too, Android 11 tested) use the same player, but it stays on whatever it was showing
  unless the intent names the port (`input_source` = `HDMI1`, as its own source picker sends; the HY300 opens its one
  port either way), and their port reports `INPUT_STATE_CONNECTED_STANDBY` even with a source on: on Allwinner boards
  standby counts as connected.
  Other HY300s (Amlogic txhd2, Android 13 tested; the build claims to be a Google `redfin`, model `t950s_be311`) have
  the same HTC home screen, but the Home button goes to JmLauncher (`com.jm.jmlauncher`), which ignores the default
  home: it opens the package in `persist.sys.home.selectpkg`, else the HTC one, and with that off and the property
  empty, a black screen. Their adb shell runs as root, so the switch sets the property (`HomeMode.JM_HOME`) and only
  then turns the HTC home off; Original and the watchdog put both back. Wireless debugging's port changes and turns
  itself off, but adb also listens on 5555 there. They carry `com.htc.htcsettings` too, but any change in its keystone
  or zoom crashes it (`SecurityException`: SurfaceFlinger doesn't know the Allwinner request code 1050): their own is
  `com.softwinner.tcorrection/.projection.ProjectionSettingActivity`, which the Keystone shortcut opens where it's
  installed.
  HY300 Pro+ (Rockchip rk3566, Android 14 tested; product `rk3566_rgo`) has no `launcherapps` system service
  (`service check launcherapps`: not found), so `LauncherApps.registerCallback` throws a NullPointerException and
  `HomeView` now catches it: the shelf doesn't refresh by itself after an install there, only when the home screen
  opens again. Its stock home is `com.htc.magcubicos`, which also holds the Wi-Fi, Bluetooth and projection settings:
  in Free My TV mode nothing answers `android.settings.SETTINGS`, so TV Settings falls back to Android TV's own
  `com.android.tv.settings/.MainSettings` by name (`HomeApps.open`), with Wi-Fi and Bluetooth; keystone and projection
  mode stay in magcubicos, out of reach while it's off (#379). Its own "ADB debug" switch turns on Wireless debugging,
  TLS-only on 5555, with no pairing screen in its settings: `com.android.tv.settings` (Activity Launcher, from
  F-Droid) has one. After pairing, `adb tcpip 5555` and Wireless debugging off leave classic adb on 5555, until the
  next restart.
- Wanbo T6 Max projector (Amlogic `tl1`, product `marconi`, Android 9 tested): adbd listens on 3333
  (`service.adb.tcp.port`, set at every start), so `Adb.port()` reads that property (5555 when it's unset or unreadable,
  and 5555 is tried when nothing listens on the property's port). Its Live TV (`com.android.tv`, Droidlogic's) opens
  `com.droidlogic.tv.settings/.TvSourceActivity` over the input at every cold start
  (`QuickKeyInfo.startDroidlogicTvSource` at the end of `onCreate`; no setting turns it off): for 8 s after we open an
  input (`HomeMode.inputOpened`, Free My TV mode only, since it's all through ADB), Back goes to that picker when it's
  in front, and the input keeps playing. Only where that activity resolves: Android 8 to 10, and from 11 only where the
  package is visible anyway (it isn't named in `<queries>`, but an activity of it matching the LAUNCHER or
  LEANBACK_LAUNCHER query there would show it; name it when a newer Droidlogic TV has the picker over an input).
  It has no tuner, so the Live TV top button counts as available when *Live TV button* points at an HDMI input
  (`Capabilities.NEED_LIVE_BUTTON`), and *At power-on* wherever there is live TV or a port (`NEED_POWER_ON`).
  Its input switch only selects the port (`portSelect`), never a device behind it, and a sleeping box isn't in its CEC
  list, so a box behind a soundbar stayed asleep: `cec_wake` (their own build; `Cec`, tested by `tests/CecTest.java`)
  writes a raw <Set Stream Path> to `/dev/cec` (`crw-rw-rw-`) through the TV's ADB (`printf '\x0f\x86\x11\x00' >
  /dev/cec` for 1.1.0.0). At power-on with `cec_wake` that goes out at once (not with the screen off, #489: the box
  would turn the TV on) and the input opens when the box shows up in `dumpsys hdmi_control` (power_status -1 until
  the TV's once-a-minute poll, so any status but 1), with a "Turning on <its CEC name>…" screen over the home screen
  until then (30 s at most; a key stays home). Without `cec_wake` it's the usual 10 s and no such screen.
  As System Audio comes on at start, its firmware presses Mute on the soundbar (`<User Control Pressed> 0x43`, two or
  three times, about 7 s apart) while its own volume stays unmuted: with `cec_unmute=true` (never by default: it
  presses keys on someone's sound system, and unmutes one they muted themselves), `HomeMode.keepAudioSystemUnmuted`
  runs on every input we open: a fresh `<Give Audio Status>` first (muted already: unmuted at once), then for 60 s
  each Mute from the TV that leaves the soundbar muted is undone, told apart by time, not by count (the CEC history is
  a ring and old lines leave it). Unmuting is Volume Up, then Volume Down only if it raised the volume: a Samsung
  HW-T5 later ignored the Mute toggle and stayed muted. <Standby> from the box (its
  `hdmi_control_auto_device_off_enabled`) left it in a standby that neither its remote nor CEC ended, until it was
  unplugged. `screencap` comes out empty; what the HDMI input receives is in `/sys/class/hdmirx/hdmirx0/info`.
- Xiaomi's Chinese firmware (MIUI TV; Redmi `MiTV-MFTP0`, Android 9 tested) has no passthrough handler either: its own
  `com.xiaomi.mitv.tvplayer/.ExternalSourceActivity` (action `com.xiaomi.mitv.tvplayer.EXTSRC_PLAY`) opens a port from
  an `input` extra (HDMI 1 to 3 are 23 to 25; there is no number for a fourth), so `inputs` keeps HDMI 1 to 3 there.
- MediaTek TVs that list one hardware tuner input per mode (Haier H32S80EFX, Google TV 14: `AnalogInputService/HW1`,
  `CableInputService/HW0`, `TunerInputService/HW0`, in no fixed order), or two of one name (a Cecotec on a Vestel base,
  Android TV 14: `TunerInputService/HW0` antenna, `/HW1` analog, HW1 listed first, #312): Live TV tunes the digital
  antenna's (`HomeApps.tunerRank`: by name, then the lowest HW number), then cable's, then analog's.
- Xiaomi's MediaTek TV Center (`com.mediatek.wwtv.tvcenter` with Xiaomi's `com.mitv.livetv.nav.TurnkeyUiMainActivity`;
  MiTV-MOOQ1, Android TV 10 tested) can't read the passthrough URI on a tuner (`doConvertUriToMtkTvChannelInfo(invalid
  uri)`) and falls back to the last source, HDMI 1 ("No signal"): Live TV sends it the tuner's channel list
  (`buildChannelsUriForInput`), which tunes the antenna.
- Sony BRAVIA (`BRAVIA_ATV2_EU`, Android TV 9 tested) lists `DvbOpv1`, the CI+ operator input (hidden and empty there),
  first among its tuners and at the satellite inputs' rank, so Live TV opened an empty channel list for satellite and
  antenna viewers alike (#340). On Sony, Live TV opens Sony's TV app (`com.sony.dtv.tvx`) the way its tile does, and
  it plays the last input and channel; a Sony without that app keeps the tuner request above.
- TVs with Fire OS built in (Xiaomi Fire TV, MediaTek, Fire OS 8 tested): the passthrough request lands on Vewd's
  HbbTV player (`com.vewd.core.tvapp`) or on Amazon's Live TV, and both play the antenna's last channel (RaiPlay's)
  instead of the port. Amazon's input player wants `com.amazon.tv.permission.TUNE_INPUT` and its home screen's switch
  `LAUNCH_INPUTS` (signature only), but `com.amazon.tv.inputpreference.service/.KaminoInputSwitchService` takes an
  `inputType` extra, the port's hardware number (`.../HdmiInputService/HW2` is 2, HDMI 1), from any app
  (`HomeApps.fireInput`). On a TCL AFTDEC012E (Fire OS 8), HDMI 4 is HW5 but the switch requires type 10; type 5
  times out waiting for input data and queues later requests. Live TV opens `com.amazon.tv.livetv/.DttIconWrapperActivity`, the antenna's entry.
  A Fire OS TV restarts quietly into standby when turned off (QHB) once it booted from power; after a reboot from
  software (`adb reboot`) every power-off restarts it with the screen on, until it's unplugged for 30 seconds.
- Fire TV Stick Lite (AFTSS, Fire OS 7.7.1.7, Android 9; the Lite remote has no volume or power buttons), tested with
  another app through ADB, without root (#479): `set-home-activity` answers `Success` and changes nothing,
  `com.amazon.tv.launcher` is a protected package, and the `CUSTOM_HOME` hook needs `RECEIVE_CUSTOM_HOME`
  (`signature|amazon`). An accessibility service binds at ~21 s of uptime and an activity it starts is on screen at
  ~22.6 s, while `BOOT_COMPLETED` reaches apps at ~60-68 s; DNS doesn't resolve yet at ~22 s. After a Home press,
  activity starts from another app wait ~5 s (the app-switch delay), from an accessibility service too. On wake from
  standby Amazon's launcher can come to the front again; on that window change the test app's service put its own app
  back in front, as after Home (seen after sleeps of up to ~10 min; the one night it didn't, the service wasn't
  running). `am force-stop` turns an app's accessibility service off. Keys from `adb shell input keyevent` don't reach
  the accessibility key filter, and neither do the TV remote's keys over CEC (`deviceId` -1, source `0x2000001`), which
  reach only the app in front. CEC: the TV's `<Standby>` puts the Stick to sleep, but the Stick never sends one to the
  TV, even with `hdmi_control_auto_device_off_enabled=1`; TV volume goes only through Amazon's Equipment Control
  (`com.amazon.tv.devicecontrol`), which is unavailable with the Lite remote. A note, not a feature (nothing here sets
  it): `settings put global com.amazon.tv.oobe.RESTRICT_REMOTE_BUTTONS 1` locks Home, Alexa, the TV (guide) button and
  the app buttons (arrows, OK, Back, Menu and media keys still work), and `com.amazon.tv.oobe/.BootCompleteReceiver`
  sets it back to 0 at ~52-65 s after every boot; with it on, Home can't bring Free My TV back either.
- CVTE boards (HiSilicon: HQ Screen / Belmicro HQS32NKHM, `TP.SK529ST.PB852A`, Android 14, #577; the one TV it ran
  on) register no `TvInputService` at all: `dumpsys tv_input` is empty, so `TvInputManager` sees no port and no tuner.
  The TV's own list is in the shared library `cn.cvte.tv.api` (`uses-library required="false"`), behind its exported
  `com.cvte.tv.api.TV_API_SERVICE` (no permission). Only where the library is there and Android's list has no hardware
  input (`HomeApps.cvteInputs`; a CVTE board with a TIF, like the Amlogic ones, stays on the standard path),
  `HomeApps.cvteRows()` binds it off the UI thread, once per process (asked again by itself when the TV doesn't
  answer), and `eventSystemInputSourceGetList()` returns `EntityInputSource` (public fields `id`, `name`, `category`,
  `status`, no getters), from which `CvteSources` makes the rows; screens are told when they arrive
  (`whenCvteArrives`, `cvteGeneration`). `eventSystemInputSourceSetInputSource(id)` switches, on its own thread, and
  then `MAIN` + `android.intent.category.TV_HOME` starts the firmware's own `TvSettingActivity`, which is what draws
  the source: the switch alone only changes the state. There: TV 21, AV 1 = 3, HDMI 1 = 9, HDMI 2 = 10, HDMI 3 = 11,
  but the ids are set per region, so none is compiled in. To read them again, watch `adb logcat` while the TV's source
  menu switches (`TVApiSystemInputSourceImpl::getCurrentInputSource`). `ACTION_TIF_PLAYER` does not switch there (it
  needs a TIF input id). The remote's Input key stays with the TV (`com.cvte.tv.globalui/.InputSourceActivity`).
  That board is flagged (`bootStalls`), so the switch refuses there: only Settings and `am start` reach the rows
  until a boot Home of ours ships turned off (#576).
- Yandex TV (YNDX-00092, `magritte`, Amlogic S905X4, Android 11 tested): the switch, a restart and the remote (Home,
  Alice) work as they are; its setup wizard turns its own HOME activity off after setup. The standard passthrough
  request lands on Yandex's channel player (`com.yandex.devices.player`), which plays the antenna whatever port it
  names, and two apps answer the channels request (Android asked each time). Its own input picker sends the passthrough
  address under the `live-tv` scheme to `com.yandex.tv.live/.playback.SourcePlaybackActivity`, which wants
  `yandex.tv.permission.ACCESS_TV_SOURCE` (normal, so the manifest asks for it); Live TV goes to
  `.playback.ChannelPlaybackActivity` there. Its home screen's Music section can't be reached: the catalogue lives in
  `com.yandex.tv.home` (off in our mode), and `com.yandex.tv.music` is only the now-playing screen ("Что-то пошло не
  так" after 10 s with nothing playing). Alice ("Алиса, включи музыку") still plays it.
  Since an update of Yandex's apps (3.382.15, December 2026) its device owner, `com.yandex.tv.services.platform`
  (`BrickController`), pins Yandex's home screen when Yandex's config says `pinHomeLauncher` (on where it doesn't
  say): `com.yandex.tv.home` comes back on 0.4 s after it goes off (log: `Home was disabled while pinned, enabled
  back`), and Home opens its `HomeActivity` though the HOME role and the preferred activity are ours (a device owner's
  persistent preferred activity, which the shell can't clear). An accessibility service is no way around it: the same
  app (`AccessibilityServiceStateManager`) writes `enabled_accessibility_services` back to its config's list at once.
  So there (`HomeMode.YANDEX`) `homeWatch`, a loop in adb's shell started and stopped with the Hikeen wake watch
  (`freemytv-home`; `pgrep -f 'freemytv-hom[e]'`), reads ActivityTaskManager's `START` lines and opens our home screen
  when HOME starts that activity (HOME only: the package also has Yandex's player and pages); ours is up 0.1-0.2 s
  later. The switch and the boot check still turn the package off, in case the pin goes away. Tested on the
  YNDX-00092 with Home pressed from three apps, through a copy renamed `io.freemytv.test` (that TV has the release).
- Realtek TVs on Hikeen boards (Romsat `D50A114D-U-T2-S`, KIVI; Android 9 tested; their `com.hikeen.*` apps tell
  them) force-stop the app in front as they go to standby (a hook in ActivityManager), so the TV woke on Realtek's
  black `FallbackHome` until Home was pressed, and nothing in the app survives the force-stop (#367).
  `HomeMode.wakeWatch` starts a shell loop through the TV's ADB (uid 2000, which the hook and `com.hikeen.cleanmaster`
  leave alone): it reads `DisplayPowerController`'s "Unblocked screen on" in the system log and opens the default home
  only while `FallbackHome` is in front. The switch and the boot check start it (a restart ends it), Original and the
  watchdog's revert stop it; `adb shell pgrep -f 'freemytv-wak[e]'` shows it. Leave `cleanmaster` on: the loop doesn't
  need it off.
- XGIMI projectors (G0035, MediaTek, Google TV 11, #544): the remote's focus button (`F12`, a global key for
  `com.xgimi.xrmservice`, protected) turns launcherx back on, and Home opens it from then on. On XGIMI, `:home`'s
  LauncherApps callback (`HomeMode.packageChanged`) runs the boot check's `verifyNow` 5 s after launcherx comes back
  on (a `HOME_BACK` job; in the first 3 minutes after a start it waits until then, at most 10 an hour). Untested on
  the TV.
- After any change, `./build.sh` must end with `Built FreeMyTV.apk`.
- LG and Samsung (`web/`): plain ES5 JavaScript and CSS without variables, grid or backdrop-filter, since older TVs
  (webOS 3 and 4, Tizen 3) run a Chromium from 2015 to 2017 (`tools/check.sh` greps for all of these); only transform
  and opacity animate. Tizen 2.4 (2016) runs WebKit 538: no Intl (`fmt` in data.js rounds by hand), SVGs need a width
  and height, and `tv.js` adds a `lite` class there that turns off shadows and transitions, which its GPU can't keep up
  with (LGs whose `navigator.deviceMemory` reads 1, up to about 1.5 GB, get it too: webOS TV Lite sets went from 25 to
  60 fps at a ratio of 2, #318, and from 45-50 to 59 at a ratio of 1, #383; Samsungs too, where a 1.5 GB UN50AU7700 at a
  ratio of 1 still stuttered with `flat` alone, #461; webOS 1 to 3, Chromium 38 with no `deviceMemory`, get it with
  `layered`, each tile and pick on its own compositor layer, measured on a 4K 60UH6150, #476); Tizen 2.4 also
  can't open the TV's settings (`TV.canOpenSettings`). Chromium before 62 (webOS 3 and 4, Tizen 3) draws a variable
  font's weights alike, so `web/fonts/` has Inter in six fixed weights (rsms/inter 4.1) and each `@font-face` falls
  back to `InterVariable.ttf` where WOFF2 isn't known (#477). Without Intl, `toLocaleDateString` ignores its options and
  writes the whole date, so `strings.js` takes weekday and month names from the catalogues there (`I18N.dateNames` in
  data.js: `weekday|`, `month|` and `monthday|` keys, the last in the form next to a day). Tizen 2.3 and 2.4 don't
  trust Let's Encrypt's ISRG root, so Open-Meteo falls back to plain http there (`getMeteo`; only coordinates and the
  forecast go in the clear). On Tizen 2.3 (2015) Netflix, YouTube and Amazon are native apps whose ids start with a
  number (`11101200001.Netflix`, `111299001912.YouTube`, `111299001578.Amazon_Video`, listed as "Amazon Video"):
  `tizen.application.launch` doesn't open them, the TV's DIAL server does (`POST http://127.0.0.1:8001/ws/apps/<name>`,
  `dialLaunch`). On Tizen 3 and 4 (2017 and 2018) `launch` answers success for Netflix and it stays black (#257); Smart
  Hub's number for it through the same server's REST API opens it, as phones do (`POST
  /api/v2/applications/11101200001`, `hubLaunch`; the TV may ask once whether to allow it). From the app that call
  may be refused (1.5 still opened it black on a MU6122; why is unconfirmed), so DIAL on port 8080 (`/ws/apps/Netflix`,
  201 on a 2017 MU6179 from a computer, #483; untested from the app) comes next, and `launch` last. On Tizen 9, some
  broadcasters' apps don't open from another app at all (#469): BBC iPlayer (`DqEoaplKlw.bbchybrid`, a 45 KB "hybrid"
  shell that loads the BBC's hosted app; a 2025 QE50LS03F) and SVT Play (an S95F) leave Free My TV and land on Smart
  Hub's home screen, with no error to catch. Tried from the page, all the same: `launch`, `launchAppControl` with the
  default and the `eden_resume` operations (with and without a `PAYLOAD`), `launch` after `hide()`, and DIAL on port
  8001 (`/ws/apps/iPlayer`, refused); the REST API answers 404 for it, by Tizen id and by Smart Hub number. Smart Hub
  itself and `0 was_execute` over SDB open it. Samsung documents no other call a page can make. On the QE50LS03F, DIAL
  on port 8080 under the app's registered name (`app_runtitle` in `0 vd_applist`: `uk.co.bbc.iPlayer`) opens it
  from a computer (`POST`, 201; without a body it wants `Content-Length: 0`, else 411), but answers 401 to the page
  (origin `file://`, on 127.0.0.1 and on the TV's own address, GET and POST alike); the remote control WebSocket
  (`ws://127.0.0.1:8001/api/v2/channels/samsung.remote.control`, `ed.apps.launch` with the Smart Hub number) gives
  `ms.channel.timeOut` with no Allow prompt. What works (Vetro found it; tried on a QE55S95F, iPlayer and Channel 4):
  these packages are a doorway whose metadata names the service's address (`http://samsung.com/tv/metadata/hbbtv.link`),
  and handing only that address to the TV's viewer (`org.tizen.hbbtv`, data `hbbtv`) opens it (`hbbtvLink`,
  `samsungHbbtv`). `getAppMetaData` needs the `application.info` privilege, a line in the manifest every TV reads, so
  it's in their own build only (`samsung_hbbtv=true`, `manifest_for` in `tizen/build.py`), never in the release until
  older TVs have installed and updated such a build. `tests/WebHbbtvTest.js` runs it on a stand-in TV; with *Home
  button* on, whether the TV's server knows that viewer (and Home then brings Free My TV back) isn't known.
  `web/tv.js` is the TV's side: on LG, Luna (`listLaunchPoints`, `launch`, the inputs; where webOS 6 and newer deny `listLaunchPoints`
  to Developer Mode apps, the list comes from the TV's remote control API on `ws://127.0.0.1:3000` once the TV has
  allowed it (it asks once; a "no" isn't asked again; firmware that gives the page its own origin,
  `file://io.freemytv-webos`, gets 1008 "invalid origin" there, and the call goes through `webos/service`, a JS
  service in the package whose handshake says `file://`; webOS 22 with 2026 firmware tested. The page also hands the
  call to the service when its socket fails before opening: newer firmware resets plain connections on 3000 (a 2024
  set, #355; a 2025 75UA841CPSA) and answers the same API over TLS on 3001 with the TV's own certificate, which the
  service tries after plain 3000 (#529; run against a stand-in only, no one has seen the prompt on such a TV yet).
  The service also runs *Return to Free My TV* (`returnWatch`, `Prefs.returnApp`, off by default, #432): while an app
  opened from the shelf or a pick is open it keeps one connection to that API, which tells it the app in front, and
  opens Free My TV again when it's `com.webos.app.home` or none (`""`, about a second earlier on webOS 25). Some TVs never
  send an update (webOS 7.6): until the first one comes it also asks every 2 s, one question at a time, on the same
  connection. It answers the TV's pings (without them the TV hangs up after about 38 s) and connects again when the
  connection drops. The row exists only on a TV already
  paired (`TV.canComeBack`), and `READ_RUNNING_APPS` is asked for only when it's turned on or running, so the pairing
  everyone else answered doesn't change. A key given for the app list alone may be refused at once for the second
  permission: `returnWatch` then asks again without the key, which makes the TV ask the person (not seen on a TV yet). `tests/WebReturnTest.js` runs it on a stand-in (`tests/webos-service.js`); its author ran an earlier form
  on one webOS 7.6 TV.
  Icons listed there are https on that certificate: one that doesn't load falls back to our logo, then the name), and until then from
  `getAppLoadStatus` over a list of known app ids, which shows the logo bundled in `web/icons/` where there is one, otherwise the name on the brand's color;
  one app per id: a site pinned to LG's home screen is a launch point under the browser's id, and the app's own
  `<id>_default` keeps the place, #534);
  on Samsung, `tizen.application` (`getAppsInfo`, `launch`), the `VIDEOSOURCE` property and
  `tizen.tvwindow.setSource` for the inputs, then Samsung's viewer (`org.tizen.tv-viewer`) to show them. The viewer
  plays whatever it played last, Samsung TV Plus's channels too, so Live TV tunes the antenna first (`tuneAntenna`,
  `tizen.tvchannel`, the `tv.channel` privilege): the last antenna channel seen when the home screen comes back
  (`noteChannel`, `fmtv.channel`), else the first one (a 2023 QN55Q60C, Tizen 9.0, went to TV Plus before; the one TV
  it was tried on). Samsung took `tizen.tvchannel` out of its API reference in 2019 (it was public, since Tizen 2.3):
  where it's missing, refuses, or a list or the tuner doesn't answer in 2.5 s, the viewer opens as before. With a
  `watchmode_key`, a Prime Video pick opens its title (`TV.takesTitle`, `samsungDeepLink`: the `eden_resume` operation
  with `{"values": "<GTI>"}` under PAYLOAD, the GTI from Watchmode's web address, #483). Disney+ (Tizen 9: the entity
  id, the address, eden_resume or view, running or not), Netflix and HBO Max open at home, so only Prime is looked up,
  and only when a pick is opened (`Data.titleLink`). On LG the title goes as the launch's `contentTarget` (a 2021
  NANO80, webOS 6, #585; no other webOS tried): Prime Video (`amazon`) takes the bare GTI, and opens at home with the
  whole address; Apple TV (`com.apple.appletv`) takes `https://tv.apple.com/<cc>/movie/…` or `/show/<id>`, the id from
  `showId` when Watchmode gives an episode's address; Disney+ opens at home there too. On both, the key can be typed
  in Home Settings > Watchmode key, the same sheet as the TMDB key's: `Prefs.watchmodeKey()` wins over
  `CONFIG.watchmodeKey`, checked with `/status/` before it's kept. Samsung's own
  data is unreliable: on Tizen 3 no app's `iconPath` loads (on Tizen 4 and 5, YouTube's and Prime Video's are a
  placeholder), so logos are bundled in `web/icons/` and keyed by app id in `SAMSUNG_ICONS` (SVGs need a width and
  height for old WebKit); some names are empty or long (`SAMSUNG_TITLES`); and Tizen 3 answers no "settings" app
  control, and `org.tizen.menu` froze 2017 and 2018 TVs (Tizen 3 and 4, #257), so TV Settings only shows from
  Tizen 5 (`TV.canOpenSettings`).
  `kids_picks` (their own build only, never in Home Settings; LG and Samsung only, and `build.sh` says the Google TV
  app isn't filtered): the picks keep what TMDB rates L or 10 for Brazil, without horror, thriller or crime. It fails
  closed: `now()` in data.js shows only titles whose check passed (`ratings`, kept 30 days), so a title with no
  Brazilian rating, a failed check, an older list or a new source of picks stays out (`tests/WebKidsTest.js`). TVmaze's
  picks have no rating, so with it there are none without a TMDB key, and *Picks without a key* isn't offered.
  `web/home.js` follows `HomeView`'s layout and behavior, so a design change on
  Android belongs there too. Text: the same catalogues as Android, packed into `i18n.js` by `tools/webapp.py` (only
  the keys `web/` uses): `tr('Live TV')`, `trf('{n} min ago', {n: 12})`, `plural('plural|…', n)` and
  `formatDate('format|h:mm a', at)` (the catalogue's SimpleDateFormat pattern, written by `web/strings.js`), and
  `tools/translate.py` reads those calls too. Built without a city (`--generic`), `web/zones.js`
  (`tools/make_zones.py`, from the tz database) turns the TV's time zone into the city, the currency and the region.
  `tools/webapp.py` is what both builds share. Preview: `python3 webos/build.py --preview` (or `tizen/build.py`), then
  open `out/webos/index.html` in a browser (a stand-in lists sample apps).
