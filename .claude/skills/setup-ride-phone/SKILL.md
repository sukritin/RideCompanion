---
name: setup-ride-phone
description: Set up an Android phone as a Ride Companion motorcycle dashboard over USB or Wi-Fi - check tools, optionally remove apps the rider picks, build and install the app, grant permissions, hide the navigation bar and status icons, start the ride. Use when the user asks to set up, install, debloat, configure or reset their ride phone.
---

Everything goes through `phone-setup/ride-setup.sh`. Read `phone-setup/README.md` first and follow its "For agents" section step by step: it says what to ask the rider (which apps to remove, places and favourites, whether to change system settings) and when `--yes` is allowed.

Run the script from the `phone-setup/` directory. Start with `./ride-setup.sh doctor`.

If no phone is connected, the rider may be new to this: walk them through section 2 of the README one step at a time (2a turns on Developer options, 2b connects by USB). Without a data cable on Android 11+, use wireless debugging (2c) with `./ride-setup.sh pair` and `./ride-setup.sh connect`, never raw `adb`.

When listing apps to remove, tell the rider most are preinstalled system apps: Android's own uninstall can't remove them, but the script removes them for the phone's user only and `restore-apps` brings any of them back.
