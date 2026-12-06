# Preparing the ride phone

No root needed. Removals are per-user, so any app can be restored and OTA updates keep working.

## 1. ADB

Enable Developer options and USB debugging, install Google's platform-tools on a PC, connect, then run `adb devices`.

## 2. List packages

```sh
adb shell pm list packages -s          # system apps
adb shell pm list packages -3          # user-installed apps
adb shell pm list packages | grep -i <brand>
```

## 3. Remove in small batches, reboot and test after each

```sh
adb shell pm uninstall -k --user 0 <package>       # remove
adb shell cmd package install-existing <package>   # restore
adb shell pm disable-user --user 0 <package>       # disable instead, when unsure
```

Start with the "Recommended" list from Universal Android Debloater (UAD-ng) for your brand.

## 4. Never remove

Google Play Services and Services Framework, Google Maps, System UI, Settings, Bluetooth, Phone and telephony, Android System WebView, text-to-speech, the keyboard, and the stock launcher until Ride Companion is set as default.

## 5. Settings

- Animation scales 0.5x or off
- Auto-sync and backup off; Play Store updates on Wi-Fi only
- Do **not** set "Background process limit" (it kills `RideService`)
- Exclude Ride Companion from battery optimisation

## 6. Measure

`adb shell dumpsys meminfo` before and after, then a 30-minute ride with navigation and music.
