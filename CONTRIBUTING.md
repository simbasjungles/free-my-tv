# Contributing to Free My TV

Thanks for helping. The full notes for the code are in [CLAUDE.md](CLAUDE.md), written for any person or assistant;
this page is the short version.

## Before you push

```bash
tools/check.sh            # everything CI runs
tools/check.sh android    # only the Google TV build and its tests
tools/check.sh web        # translations, the LG and Samsung packages, ES5 in web/
```

CI (`.github/workflows/check.yml`) runs the same script with JDK 17, build-tools 34.0.0 and android-34. A newer SDK on
your computer can let through a call that fails there.

## What to keep

- **Small and fast.** Plain Java 8 with no Gradle and no libraries, minSdk 26. Nothing is allocated while drawing.
- **The way back.** *Original* and the watchdog must keep working. System apps are never uninstalled, only turned off
  through `HomeMode`. The Always list in CLAUDE.md has the rest.
- **Off until asked for.** A feature that talks to a new address, reads something new on the TV or needs a new Android
  permission starts off, and the README's Privacy section says what it does. Open an issue first: the owner decides on
  those.
- **No secrets.** Never commit `config.properties`, `*.keystore` or any key.
- **LG and Samsung** (`web/`) stay ES5, with no CSS variables, grid or backdrop-filter: `tools/check.sh web` checks it.

## Text and languages

On-screen text goes through `Ui.tr("English")` (`tr('English')` in `web/`). After changing text, run
`python3 tools/translate.py`: it lists what each language lacks, and every key goes in every catalogue. Portuguese,
Spanish, German, Russian, Thai and Turkish are hand translations, never replaced by machine ones.

## Pull requests

One change per pull request; it's easier to say yes to a small one. Say which TV you tried it on, or that you didn't:
anything that turns apps off, changes Home or the remote's keys needs a real TV. In logs and reports, leave out keys,
tokens, addresses and your Wi-Fi's name.
