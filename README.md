# Dumb Mode

A home screen for your Pixel that turns it into a dumb phone until you pass a hurdle.

## What it does

- **Dumb mode:** a black screen with a clock and a plain list of the apps you allow. Any other app (Chrome, Play Store, anything not ticked) is sent straight back to the home screen, even if it is opened from a link or a notification.
- **Smart mode:** every app works, for a set time (15 minutes to start with). Then it closes itself.
- **Hurdles** to get from dumb to smart. Switch on any mix; all that are on must be passed:
  - **Wait:** a countdown (10 minutes to start with). You can use the phone meanwhile. Once finished you have 10 minutes to use it.
  - **Type a phrase:** a long sentence typed exactly. Pasting is refused.
  - **Set hours:** smart mode only opens in a daily time window.
  - **Daily limit:** a maximum number of times per day.
- **Hotspot, Bluetooth, Wi-Fi** links on the home screen open just that settings page for 3 minutes.
- **Black and white** screen in dumb mode (optional).
- Setup can only be opened in smart mode, so you cannot weaken it on impulse.
- Phone calls, the keyboard and system pop-ups are never blocked.

## Install

1. On the phone: **Settings → About phone**, tap **Build number** seven times. Then **Settings → System → Developer options → USB debugging** on.
2. Plug the phone into this PC. Unlock it and tap **Allow** on the "Allow USB debugging?" box.
3. In this folder, run:

   ```
   powershell -ExecutionPolicy Bypass -File install.ps1
   ```

   That installs the app, turns the blocker on, and makes it the home screen.
4. On the phone: tap **Open setup**, choose your apps and hurdles, then **Lock into dumb mode**.

WhatsApp, Signal, Gmail, Spotify, Phone, Messages, Camera, Maps and common podcast and audiobook apps are ticked for you if installed. Tick anything else you use (for example Sirin).

## Getting out if something goes wrong

- From the PC: `adb uninstall app.dumbmode` (the full command is printed at the end of install.ps1).
- Without a PC: restart the phone in safe mode (hold the power button, then press and hold "Power off"). Safe mode turns the blocker off, and you can uninstall the app from Settings.

These are deliberate escape hatches. They take a few minutes, which is the point.

## Known limits

- The phone's Settings app is blocked in dumb mode apart from the three shortcut pages. To change anything else, open smart mode.
- While a shortcut's 3 minutes are running, the rest of Settings is reachable too.
- This has been compiled and its rules are unit-tested, but it has not yet been run on a phone.

## Changing it

The code is in `app/src/main/java/app/dumbmode/`:

| File | What it is |
|---|---|
| `HomeActivity.kt` | The home screen |
| `BlockerService.kt` | The blocker |
| `UnlockActivity.kt` | The hurdles screen |
| `SettingsActivity.kt` | Setup |
| `AppListActivity.kt` | App list and app chooser |
| `Rules.kt` | The hurdle rules (tested in `app/src/test`) |
| `Apps.kt` | Which apps are suggested and which system parts are never blocked |
| `ScoutActivity.kt`, `Scout.kt`, `ScoutRules.kt` | PhD scouting screen, feed fetch from GitHub, twice-daily check and notifications |

Rebuild with `powershell -ExecutionPolicy Bypass -File build.ps1`, then run `install.ps1` again.

`scout/` holds the weekly PhD scout feed (feed.json, schema v1) and digests, read by the app's PhD scouting screen.
