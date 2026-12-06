---
name: setup-ride-phone
description: Set up an Android phone as a Ride Companion motorcycle dashboard over USB - check tools, optionally remove apps the rider picks, build and install the app, grant permissions, hide the navigation bar and status icons, start the ride. Use when the user asks to set up, install, debloat, configure or reset their ride phone.
---

Everything goes through `phone-setup/ride-setup.sh`. Read `phone-setup/README.md` first and follow its "For agents" section step by step: it says what to ask the rider (which apps to remove, places and favourites, whether to change system settings) and when `--yes` is allowed.

Run the script from the `phone-setup/` directory. Start with `./ride-setup.sh doctor`.
