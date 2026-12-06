# Preparing the ride phone

**Use `phone-setup/ride-setup.sh`** (see `phone-setup/README.md`): it does all of this, lets the rider pick which apps to remove, keeps a protected list, logs removals and restores them. This page keeps the manual commands for reference.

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

Google Play Services and Services Framework, Google Maps, System UI, Settings, Bluetooth, Phone and telephony, Android System WebView, text-to-speech, the keyboard, and the stock launcher (Ride Companion is a normal app, not the home screen).

## 5. Settings

- Animation scales 0.5x or off
- Auto-sync and backup off; Play Store updates on Wi-Fi only
- Do **not** set "Background process limit" (it kills `RideService`)
- Exclude Ride Companion from battery optimisation

## 6. Full-screen map: hide the system bars

Tested on the Motorola Edge 40 Neo (Android 15), 6 Dec 2026.

```sh
# Bottom bar: gesture navigation with the hint line hidden. Survives reboots.
adb shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural
adb shell cmd overlay enable com.android.internal.systemui.navbar.hidegestural

# Status bar: hide the clock and system icons. Survives reboots.
adb shell settings put secure icon_blacklist "clock,alarm_clock,rotate,headset,data_saver,ime,sync_failing,sync_active,nfc,tty,speakerphone,cdma_eri,data_connection,phone_evdo_signal,phone_signal,secure,managed_profile,cast,vpn,bluetooth,camera,microphone,location,mute,volume,zen,csg,network_speed,active_stylus,ims,ethernet,wifi,hotspot,mobile,airplane,battery,sensors_off"

# Status bar: hide notification icons too. Lost on every reboot; re-run after power-on.
adb shell cmd statusbar send-disable-flag notification-icons
```

What remains: a faint strip at the top where Google Maps shades the map under the empty status bar, and the black band on the camera side, which Maps keeps clear of the camera cutout.

With gesture navigation, swiping in from the left edge means Back. Ride Companion excludes its handle from that gesture so the swipe opens the panel instead; elsewhere on the left edge, Back still works. Go Home by swiping up from the bottom edge.

To undo:

```sh
adb shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.threebutton
adb shell settings delete secure icon_blacklist
adb shell cmd statusbar send-disable-flag none
```

## 7. Measure

`adb shell dumpsys meminfo` before and after, then a 30-minute ride with navigation and music.
