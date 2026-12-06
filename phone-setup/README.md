# Phone setup: turn an Android phone into a Ride Companion dashboard

`ride-setup.sh` sets up a phone over USB or Wi-Fi, from a Mac or Linux computer:

1. **Checks** the computer and the phone.
2. **Removes unneeded apps**, only the ones you pick. This step is optional.
3. **Builds** Ride Companion from this repo.
4. **Installs** it and grants its permissions. It's a normal app with an icon; the phone keeps its own home screen.
5. **Tunes** the phone for riding: the screen stays on, the navigation bar and status bar icons are hidden, and animations are shorter.
6. **Starts** the ride: Google Maps full screen, with the Ride Companion handle on the left edge.

It works on any Android 9+ phone. Nothing needs root, and everything it changes can be undone (see [Undo](#undo)).

You can run it yourself, or ask an AI agent (such as Claude Code) to "set up my phone for Ride Companion". The [For agents](#for-agents) section tells the agent what to do and what to ask you.

## 1. Prepare the computer

| Needed | For | Install (Mac) | Install (Linux, Debian/Ubuntu) |
| --- | --- | --- | --- |
| `adb` | Talking to the phone | `brew install --cask android-commandlinetools` | `sudo apt install android-sdk-platform-tools` |
| JDK 17 | Building the app | `brew install openjdk@17` | `sudo apt install openjdk-17-jdk` |
| Android SDK | Building the app | Same cask as `adb`, or Android Studio | Android Studio, or the command-line tools |
| `python3`, `curl` | `configure`, and a more reliable Gradle download | Preinstalled | Usually preinstalled |

The script finds these by itself in the usual places, including Homebrew and Android Studio's bundled JDK. On Windows, use WSL with USB passthrough, or run the steps by hand from Android Studio.

## 2. Prepare the phone

The computer talks to the phone through **debugging**, which is hidden in a menu called **Developer options**. You turn
it on once; it takes about two minutes. Then connect **by USB cable** (simplest) or **over Wi-Fi** (Android 11+).

### 2a. Turn on Developer options

1. Open **Settings** and find **Build number**. Where it is depends on the brand:

   | Phone | Where "Build number" is |
   | --- | --- |
   | Motorola, Google Pixel, Nokia, most others | Settings > **About phone** > Build number (at the bottom) |
   | Samsung | Settings > **About phone** > **Software information** > Build number |
   | Xiaomi, Redmi, POCO | Settings > **About phone** > tap **OS version** (or **MIUI version**) instead |
   | OnePlus, OPPO, realme | Settings > **About device** > **Version** > Build number |
   | vivo | Settings > **About phone** > **Software version** |

   Can't find it? Type "build number" in the search box at the top of Settings.
2. **Tap Build number 7 times**, quickly. After a few taps the phone counts down ("You are now 3 steps away from
   being a developer"). If it asks for your PIN or pattern, enter it.
3. You'll see **"You are now a developer!"**. Nothing else on the phone changes.
4. The new **Developer options** menu is usually at **Settings > System > Developer options**. On Samsung it's at
   the bottom of Settings; on Xiaomi it's under **Settings > Additional settings**. Searching Settings for
   "developer" also finds it.

### 2b. Connect by USB (recommended)

1. In **Developer options**, turn on **USB debugging** and confirm.
   - Xiaomi, Redmi, POCO: also turn on **Install via USB** and **USB debugging (Security settings)**. These need a
     Mi account and a SIM in the phone.
2. Plug the phone into the computer with a cable that carries data (some charging-only cables don't).
3. Unlock the phone. A box asks **"Allow USB debugging?"**: tick **Always allow from this computer** and tap
   **Allow**.
   - No box? Pull down the notification shade, tap the USB notification and pick **File transfer**, then replug.
4. Check on the computer: `./ride-setup.sh doctor` should show the phone's model.

### 2c. Or connect over Wi-Fi (wireless debugging, Android 11 and newer)

Use this if you don't have a data cable. The phone and the computer must be on **the same Wi-Fi network**.

1. In **Developer options**, turn on **Wireless debugging** and tap **Allow** on "Allow wireless debugging on this
   network?".
2. Tap the words **Wireless debugging** (not the switch) to open its screen, then tap **Pair device with pairing
   code**. The phone shows a six-digit **Wi-Fi pairing code** and an **IP address & Port** such as `192.168.1.23:37145`.
3. On the computer, with that screen still open:

   ```sh
   ./ride-setup.sh pair 192.168.1.23:37145 123456     # address and code from the pairing box
   ```

4. Close the pairing box. The Wireless debugging screen itself shows another **IP address & Port** (same address,
   **different port**). Connect to that one:

   ```sh
   ./ride-setup.sh connect 192.168.1.23:41231
   ```

5. Check with `./ride-setup.sh doctor`. You pair only once per computer; next time just turn Wireless debugging on
   and run `connect` with the port it shows (the port changes each time).

Good to know:
- Wireless debugging switches itself off when the phone changes Wi-Fi network or restarts. Turn it on again and
  `connect`.
- Keep the phone on a charger; building and installing takes a few minutes.
- Turn Wireless debugging off when you're done, and only use it on Wi-Fi you trust (home, not public Wi-Fi).
- Android 9 or 10: there's no Wireless debugging. Connect by USB once, run `adb tcpip 5555`, unplug, then
  `./ride-setup.sh connect <phone's Wi-Fi IP>:5555` (the IP is in Settings > About phone > Status). This lasts until
  the phone restarts.

### 2d. Google Maps

Make sure Google Maps is installed and signed in. Ride Companion uses the real Google Maps app for everything.

## 3. Run it

```sh
cd phone-setup
./ride-setup.sh all          # the whole setup; asks before removing any app
```

Or step by step:

```sh
./ride-setup.sh doctor       # check computer and phone
./ride-setup.sh debloat      # optional: pick which apps to remove
./ride-setup.sh build        # build the app (first time: a few minutes)
./ride-setup.sh install      # install and grant permissions
./ride-setup.sh configure --home "MG Road, Bengaluru" --office "Whitefield, Bengaluru" \
    --favourite "Mom:+919800000000" --favourite "Rahul:+919800000001" --safety gentle
./ride-setup.sh tune         # screen, animations, hide the bars
./ride-setup.sh start        # Google Maps + the panel handle
```

`configure` is optional. The same places and safety level can be set on Ride Companion's screen on the phone (open it from its app icon), and favourites are picked there straight from the phone's contacts.

**Riding and not riding.** The phone stays a normal phone. Open **Ride Companion** from its app icon and tap **Start riding**: Google Maps opens full screen with the panel handle on the left edge.
- **Ending a ride:** open Ride Companion again and tap **End ride**, or hold the **speed readout** at the top of the open panel. During a ride the same screen also offers **Back to map**.
- **Restarts:** if the phone restarts in the middle of a ride (bike switched off and on), the ride comes back by itself.

**After every reboot of the phone**, run `./ride-setup.sh statusbar`. Android forgets the hidden notification icons when it restarts; everything else stays.

With several phones connected, pick one: `./ride-setup.sh -s <serial> <command>` (serials from `adb devices`).

## Commands

| Command | What it does |
| --- | --- |
| `all [--skip-tests]` | `doctor`, then asks about removing apps, then `build`, `install`, `tune`, `start` |
| `doctor` | Checks `adb`, JDK 17 and the Android SDK, the phone's model and Android version, Google Maps, and Ride Companion's permissions |
| `pair IP:PORT [CODE]` | Wireless debugging: pairs with the code from the phone's "Pair device with pairing code" box (Android 11+) |
| `connect IP:PORT` | Wireless debugging: connects to the address on the phone's Wireless debugging screen |
| `debloat` | Lists removable apps in groups and asks which to remove (needs a terminal) |
| `debloat --list [--all]` | Lists only. `--all` also lists every other system app that isn't protected |
| `debloat --remove a,b,c` | Removes exactly these packages, after a confirmation (`--yes` skips it) |
| `debloat --suggested` | Removes every app in the Suggested group, after a confirmation |
| `restore-apps [pkg ...]` | Puts back apps removed with `debloat` (all of them if none are named) |
| `build [--skip-tests]` | Builds the debug app with Gradle (runs the core unit tests first unless skipped) |
| `install [--apk FILE]` | `--apk` installs another APK, such as a release build, instead of the debug build. Installs the app and grants everything it needs: phone, contacts and location permissions, drawing over Maps, notification access (music control and Maps' next turn), no battery optimisation |
| `configure ...` | `--home TEXT`, `--office TEXT`, `--favourite "Name:number"` (up to 3), `--safety off\|gentle\|strict` |
| `tune [--keep-navbar] [--keep-statusbar]` | Applies the riding settings (below) and records the originals first |
| `statusbar` | Hides notification icons again (needed after each reboot) |
| `untune` | Restores every setting `tune` changed |
| `start` | Starts a ride and checks Google Maps came to the front |
| `uninstall` | Removes Ride Companion |

Global options: `-s SERIAL` picks the phone; `--yes` skips confirmations.

## Removing apps (debloat)

Removing apps is optional. The script never removes anything you didn't pick and confirm.

Most listed apps are **system apps**: they came preinstalled, so the phone's own uninstall button can't remove them. The script removes them for the phone's user only (see *How removal works* below), so nothing is deleted for good and any of them can be put back. It lists what's on the phone in three groups:

- **Suggested:** preinstalled apps a ride phone doesn't need, such as app installers, ad and feed services, Meet, Google TV and retail demos. Listed in `lists/recommended-common.txt` plus a brand list when one exists (`lists/recommended-<manufacturer>.txt`; there are lists for Motorola, Samsung and Xiaomi).
- **Optional:** apps some riders keep, such as YouTube, Clock and Files (`lists/optional.txt`).
- **Installed by you:** your own apps. They're listed so you can choose, and never removed unless you pick them.

In the terminal you answer with numbers (`1-5 9 12`), or `s` for all suggested, or press Enter to keep everything. You then confirm the final list.

**Protected apps** (`lists/protected.txt`) are never removed, even if named. They include Google Play Services, the Play Store, Google Maps, WebView and Chrome, text-to-speech, the Google app (Assistant), YouTube Music and Spotify, Phone, Contacts, Messages, the keyboard, System UI, Settings, Bluetooth, Android Auto, the stock launcher, setup and settings providers, thermal and battery services, and device-financing locks.

**How removal works:** `pm uninstall -k --user 0`. The app is removed for the phone's user but stays in the system image, so `restore-apps` brings it back and system updates keep working. Each removal is logged in `state/<serial>/removed.txt`. After removing apps, reboot the phone and check that calls, Maps and music still work.

To add a brand, create `lists/recommended-<manufacturer>.txt`. The manufacturer is what `adb shell getprop ro.product.manufacturer` prints, in lowercase. Use one package per line with a `# description`.

## What `tune` changes

| Setting | Riding value | Why |
| --- | --- | --- |
| Screen timeout | 30 min, and never sleeps while powered (`stay_on_while_plugged_in`) | The dashboard must stay on |
| Animations | 0.5x | Snappier on low-RAM phones |
| Navigation bar | Gesture navigation with the hint line hidden: swipe up from the bottom for Home, in from a side for Back | Maps gets the full height |
| Google Maps picture-in-picture | Off | Maps would float a mini-map over Ride Companion's buttons; the MAP button brings Maps back instead |
| Status bar | Clock and system icons hidden (`icon_blacklist`). Notification icons hidden until the next reboot | Only a faint strip of the map's own shading remains |

Limits:
- **Status bar:** it can't be removed completely without root.
- **Gesture line:** phones without the "hidden gesture hint" option keep a thin gesture line.
- **Back gesture on the handle:** swiping in from the left edge means Back with gesture navigation. Ride Companion claims its own handle so that swipe opens the panel; elsewhere on the left edge, Back still works.

## Undo

```sh
./ride-setup.sh untune         # all settings back to how they were before the first 'tune'
./ride-setup.sh restore-apps   # every app removed with 'debloat'
./ride-setup.sh uninstall      # remove Ride Companion
```

`state/<serial>/` holds the original settings and the removal log. It's kept out of git; don't delete it while you may still want to undo.

## Troubleshooting

| Problem | Fix |
| --- | --- |
| "No phone found" | Check the cable carries data, USB debugging is on, and the phone is unlocked. Over Wi-Fi: rerun `connect` with the port now shown on the Wireless debugging screen |
| No "Build number" to tap | Search Settings for "build number"; on Xiaomi tap OS version / MIUI version instead (section 2a) |
| `pair` fails | The code and port change every time the pairing box opens. Open it again and use the new ones; both devices must be on the same Wi-Fi |
| "connected but not authorised" | Unlock the phone and tap Allow on the USB debugging prompt. If it doesn't appear: Developer options > Revoke USB debugging authorisations, then replug |
| Gradle download times out | The script already fetches Gradle with `curl` when the wrapper hasn't. Rerun `build` |
| Install blocked (Play Protect, or Xiaomi "Install via USB") | Accept the prompt on the phone, or turn on Install via USB, then rerun `install` |
| `start` stops at Ride Companion's screen | Something is still missing there (a permission or setup values). Finish it on the phone and tap Start riding |
| Notification icons back after a reboot | `./ride-setup.sh statusbar` |
| Navigation bar back after a system update | `./ride-setup.sh tune` |

## For agents

When the rider asks you to set up their phone for Ride Companion:

1. **Run `./ride-setup.sh doctor`** from `phone-setup/` and fix what it reports.
   - Missing tools: show the rider the install command it prints and ask before installing anything on their computer.
   - No phone or not authorised: tell the rider exactly what to do on the phone (section 2) and wait for them. For a beginner, walk through 2a (Developer options) step by step, then 2b (USB). If they have no data cable and Android 11+, use 2c: ask them to read out the pairing address and code, run `./ride-setup.sh pair <ip:port> <code>`, then ask for the address on the Wireless debugging screen and run `./ride-setup.sh connect <ip:port>`. The pairing code is a one-time secret: use it only in that command.
2. **Ask whether they want to remove apps.** Don't assume.
   - If yes: run `./ride-setup.sh debloat --list`, show the groups, and ask which to remove. Say that most are preinstalled system apps that Android's own uninstall can't remove: the script removes them for this phone's user only, and `restore-apps` brings them back. The Suggested group is a sensible default; never pick "Installed by you" apps for them.
   - Then run `./ride-setup.sh debloat --remove <their packages, comma-separated> --yes`, only with the packages they chose.
   - The interactive menu needs a terminal, so use `--list` and `--remove`.
3. **Run `./ride-setup.sh build`**, then **`install`**. If the phone shows a prompt (Play Protect, Install via USB), tell the rider to accept it, then rerun.
4. **Ask for their places and safety level** (or offer to skip; they can set them on the phone), then run `configure`. Favourites are easiest on the phone: tap a slot on Ride Companion's screen and pick from contacts. Only pass `--favourite` if the rider gives you names and numbers. Treat addresses and phone numbers as private: pass them only to `configure`, don't write them anywhere else. `configure` deletes its temporary copies.
5. **Ask before `tune`.** It changes system settings: navigation becomes gesture-based and the status bar icons are hidden. Explain that it can be undone with `untune`, then run it (or `tune --keep-navbar` / `--keep-statusbar` if they want those kept).
6. **Run `./ride-setup.sh start`** and tell the rider:
   - turn the phone to landscape;
   - the handle is on the left edge;
   - next time, open Ride Companion from its app icon and tap Start riding; End ride is on the same screen;
   - run `./ride-setup.sh statusbar` after every reboot.

Rules:
- **Use `--yes` only for something the rider agreed to in this conversation.**
- **Never edit `lists/protected.txt` to get an app removed.** Tell the rider why the app is protected instead.
- **If a command fails, read its message.** It says what to do; don't work around it with raw `adb` commands that skip the safety checks.
