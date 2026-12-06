#!/usr/bin/env bash
# ride-setup.sh: turn an Android phone into a Ride Companion dashboard over USB (ADB).
# Works for any Android 9+ phone. Read README.md next to this file first; "./ride-setup.sh help" lists commands.
#
# Bash 3.2 compatible (macOS default shell). Needs: adb, and for "build" a JDK 17 and the Android SDK.

set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO="$(cd "$HERE/.." && pwd)"
LISTS="$HERE/lists"
PKG="app.ridecompanion"
ACTIVITY="$PKG/.MainActivity"
LISTENER="$PKG/app.ridecompanion.adapters.RideNotificationListener"
APK="$REPO/app/build/outputs/apk/debug/app-debug.apk"
MAPS_PKG="com.google.android.apps.maps"
RUNTIME_PERMS="READ_PHONE_STATE ANSWER_PHONE_CALLS CALL_PHONE READ_CALL_LOG READ_CONTACTS ACCESS_COARSE_LOCATION ACCESS_FINE_LOCATION POST_NOTIFICATIONS"
# Every status bar icon slot Android knows; hiding them all leaves an empty status bar over the map.
STATUS_ICONS="clock,alarm_clock,rotate,headset,data_saver,ime,sync_failing,sync_active,nfc,tty,speakerphone,cdma_eri,data_connection,phone_evdo_signal,phone_signal,secure,managed_profile,cast,vpn,bluetooth,camera,microphone,location,mute,volume,zen,csg,network_speed,active_stylus,ims,ethernet,wifi,hotspot,mobile,airplane,battery,sensors_off"

ADB=""
SERIAL="${ANDROID_SERIAL:-}"
SDK=""
JDK=""
SDK_INT=0
STATE=""
ASSUME_YES=0

# ---------------------------------------------------------------- output

step() { printf '\n==> %s\n' "$*"; }
ok()   { printf '  ok    %s\n' "$*"; }
info() { printf '  ..    %s\n' "$*"; }
warn() { printf '  warn  %s\n' "$*"; }
die()  { printf '\nerror: %s\n' "$*" >&2; exit 1; }

has_tty() { [ -t 0 ] && [ -t 1 ]; }

confirm() { # confirm "question" -> 0 if yes
    if [ "$ASSUME_YES" -eq 1 ]; then return 0; fi
    has_tty || die "Needs confirmation but there is no terminal to ask in. Rerun with --yes once the rider has agreed."
    local answer
    printf '%s [y/N] ' "$1"
    read -r answer </dev/tty || answer=""
    case "$answer" in y|Y|yes|YES) return 0 ;; *) return 1 ;; esac
}

# ---------------------------------------------------------------- computer tools

sdk_candidates() {
    [ -n "${ANDROID_HOME:-}" ] && echo "$ANDROID_HOME"
    [ -n "${ANDROID_SDK_ROOT:-}" ] && echo "$ANDROID_SDK_ROOT"
    [ -f "$REPO/local.properties" ] && sed -n 's/^sdk\.dir=//p' "$REPO/local.properties"
    echo "$HOME/Library/Android/sdk"
    echo "$HOME/Android/Sdk"
    echo "/opt/homebrew/share/android-commandlinetools"
    echo "/usr/local/share/android-commandlinetools"
    echo "/usr/lib/android-sdk"
    return 0
}

find_sdk() {
    [ -n "$SDK" ] && return 0
    local d
    while IFS= read -r d; do
        if [ -n "$d" ] && { [ -d "$d/platforms" ] || [ -d "$d/platform-tools" ] || [ -d "$d/cmdline-tools" ]; }; then
            SDK="$d"; return 0
        fi
    done < <(sdk_candidates)
    return 1
}

find_adb() {
    [ -n "$ADB" ] && return 0
    if command -v adb >/dev/null 2>&1; then ADB="$(command -v adb)"; return 0; fi
    find_sdk || true
    if [ -n "$SDK" ] && [ -x "$SDK/platform-tools/adb" ]; then ADB="$SDK/platform-tools/adb"; return 0; fi
    return 1
}

java_major() { "$1/bin/java" -version 2>&1 | sed -n 's/.*version "\([0-9]*\).*/\1/p' | head -1; }

jdk_candidates() {
    [ -n "${JAVA_HOME:-}" ] && echo "$JAVA_HOME"
    if [ -x /usr/libexec/java_home ]; then /usr/libexec/java_home -v 17 2>/dev/null || true; fi
    echo "/opt/homebrew/opt/openjdk@17"
    echo "/usr/local/opt/openjdk@17"
    echo "/Applications/Android Studio.app/Contents/jbr/Contents/Home"
    echo "/opt/android-studio/jbr"
    ls -d /usr/lib/jvm/*17* 2>/dev/null || true
    return 0
}

# The project builds with a Java 17 toolchain, so look for a 17 specifically.
find_jdk() {
    [ -n "$JDK" ] && return 0
    local d
    while IFS= read -r d; do
        if [ -n "$d" ] && [ -x "$d/bin/java" ] && [ "$(java_major "$d")" = "17" ]; then JDK="$d"; return 0; fi
    done < <(jdk_candidates)
    return 1
}

install_hint() {
    case "$(uname -s)" in
        Darwin) echo "brew install openjdk@17 && brew install --cask android-commandlinetools" ;;
        Linux)  echo "sudo apt install openjdk-17-jdk android-sdk-platform-tools   (or install Android Studio)" ;;
        *)      echo "install JDK 17 and Android Studio (or the Android command-line tools)" ;;
    esac
}

# ---------------------------------------------------------------- phone

# </dev/null: adb would otherwise swallow the caller's stdin (e.g. the rest of a file being read in a loop).
adb_() { "$ADB" -s "$SERIAL" "$@" </dev/null; }
sh_()  { "$ADB" -s "$SERIAL" shell "$@" </dev/null | tr -d '\r'; }

need_device() {
    find_adb || die "adb not found. Install it: $(install_hint)"
    if [ -z "$SERIAL" ]; then
        local ready unauth count
        ready="$("$ADB" devices | awk 'NR>1 && $2=="device" {print $1}')"
        unauth="$("$ADB" devices | awk 'NR>1 && $2=="unauthorized" {print $1}')"
        count="$(printf '%s' "$ready" | grep -c . || true)"
        if [ "$count" -eq 0 ]; then
            [ -n "$unauth" ] && die "Phone $unauth is connected but not authorised. Unlock it and tap 'Allow' on the 'Allow USB debugging?' prompt (tick 'Always allow'), then rerun."
            die "No phone found. Connect it by USB with USB debugging on, or over Wi-Fi with './ride-setup.sh pair' and 'connect' (README: 'Prepare the phone'), then rerun."
        fi
        [ "$count" -gt 1 ] && die "Several phones connected: $(echo $ready). Pick one: ./ride-setup.sh -s <serial> <command>"
        SERIAL="$ready"
    fi
    [ "$("$ADB" -s "$SERIAL" get-state 2>/dev/null || true)" = "device" ] || die "Phone $SERIAL is not ready (check the USB debugging prompt on the phone)."
    SDK_INT="$(sh_ getprop ro.build.version.sdk)"
    STATE="$HERE/state/$SERIAL"
    mkdir -p "$STATE"
}

installed() { sh_ pm path "$1" 2>/dev/null | grep -q '^package:'; }

# ---------------------------------------------------------------- doctor

cmd_doctor() {
    step "Computer"
    if find_adb; then ok "adb: $ADB"; else warn "adb missing. Install: $(install_hint)"; fi
    if find_jdk; then ok "JDK 17: $JDK"; else warn "JDK 17 missing (needed for 'build'). Install: $(install_hint)"; fi
    if find_sdk; then ok "Android SDK: $SDK"; else warn "Android SDK missing (needed for 'build'). Install: $(install_hint)"; fi
    if [ -f "$APK" ]; then ok "App already built: ${APK#$REPO/}"; else info "App not built yet (run: build)"; fi

    step "Phone"
    find_adb || die "Cannot check the phone without adb."
    need_device
    local model android
    model="$(sh_ getprop ro.product.manufacturer) $(sh_ getprop ro.product.model)"
    android="$(sh_ getprop ro.build.version.release)"
    ok "$model, Android $android (API $SDK_INT), serial $SERIAL"
    [ "$SDK_INT" -ge 28 ] || warn "Ride Companion needs Android 9 (API 28) or newer."
    if installed "$MAPS_PKG"; then ok "Google Maps installed"; else warn "Google Maps is not installed: install it from the Play Store first."; fi
    if installed "$PKG"; then
        ok "Ride Companion installed ($(sh_ dumpsys package "$PKG" | sed -n 's/.*versionName=//p' | head -1))"
        if sh_ appops get "$PKG" SYSTEM_ALERT_WINDOW | grep -q allow; then ok "Draw over Maps: allowed"; else warn "Draw over Maps: not allowed (run: install)"; fi
        if sh_ settings get secure enabled_notification_listeners | grep -q "$PKG"; then ok "Notification access: on"; else warn "Notification access: off (run: install)"; fi
    else
        info "Ride Companion not installed yet (run: build, then install)"
    fi
    info "Screen timeout: $(sh_ settings get system screen_off_timeout) ms; navigation mode: $(sh_ settings get secure navigation_mode) (0 = buttons, 2 = gestures)"
}

# ---------------------------------------------------------------- debloat

list_pkgs() { sed -e 's/#.*//' "$1" | awk 'NF {print $1}'; }

describe() { # describe <pkg> <file>
    grep -E "^$1([[:space:]]|$)" "$2" 2>/dev/null | head -1 | sed -n 's/^[^#]*#[[:space:]]*//p'
}

is_protected() {
    local entry
    for entry in $(list_pkgs "$LISTS/protected.txt"); do
        case "$entry" in
            *\*) case "$1" in "${entry%\*}"*) return 0 ;; esac ;;
            *)   [ "$1" = "$entry" ] && return 0 ;;
        esac
    done
    [ "$1" = "$PKG" ]
}

# Writes $STATE/candidates.tsv: number <TAB> group <TAB> package <TAB> description
build_candidates() {
    local show_all="$1" out="$STATE/candidates.tsv" n=0 pkg desc file manu
    local system_pkgs user_pkgs seen=" "
    system_pkgs="$(sh_ pm list packages -s | sed 's/^package://' | sort)"
    user_pkgs="$(sh_ pm list packages -3 | sed 's/^package://' | sort)"
    manu="$(sh_ getprop ro.product.manufacturer | tr 'A-Z' 'a-z')"
    : >"$out"

    add() { n=$((n + 1)); printf '%s\t%s\t%s\t%s\n' "$n" "$1" "$2" "$3" >>"$out"; seen="$seen$2 "; }
    present() { printf '%s\n%s\n' "$system_pkgs" "$user_pkgs" | grep -qx "$1"; }

    for file in "$LISTS/recommended-common.txt" "$LISTS/recommended-$manu.txt"; do
        [ -f "$file" ] || continue
        for pkg in $(list_pkgs "$file"); do
            case "$seen" in *" $pkg "*) continue ;; esac
            present "$pkg" && ! is_protected "$pkg" && add "Suggested" "$pkg" "$(describe "$pkg" "$file")"
        done
    done
    for pkg in $(list_pkgs "$LISTS/optional.txt"); do
        case "$seen" in *" $pkg "*) continue ;; esac
        present "$pkg" && ! is_protected "$pkg" && add "Optional" "$pkg" "$(describe "$pkg" "$LISTS/optional.txt")"
    done
    for pkg in $user_pkgs; do
        case "$seen" in *" $pkg "*) continue ;; esac
        is_protected "$pkg" || add "Installed by you" "$pkg" "user-installed app"
    done
    if [ "$show_all" = 1 ]; then
        for pkg in $system_pkgs; do
            case "$seen" in *" $pkg "*) continue ;; esac
            is_protected "$pkg" || add "Other system apps" "$pkg" "system app: remove only if you know what it is"
        done
    fi
    return 0
}

print_candidates() {
    local file="$STATE/candidates.tsv" group="" num g pkg desc
    if [ ! -s "$file" ]; then info "Nothing to remove: none of the listed apps are on this phone."; return 0; fi
    printf '\n  Most of these came preinstalled (system apps), so Android\x27s own uninstall can\x27t remove them.\n'
    printf '  This removes them for the phone\x27s user only: they stay in the system image, and\n'
    printf '  ./ride-setup.sh restore-apps brings any of them back. Apps the phone needs are never listed.\n'
    while IFS="$(printf '\t')" read -r num g pkg desc; do
        if [ "$g" != "$group" ]; then
            group="$g"
            case "$g" in
                Suggested) printf '\n  Suggested: not needed on a ride phone\n' ;;
                Optional) printf '\n  Optional: some riders keep these\n' ;;
                "Installed by you") printf '\n  Installed by you: your own apps, removed only if you pick them\n' ;;
                *) printf '\n  %s\n' "$g" ;;
            esac
        fi
        printf '  %4s  %-48s %s\n' "$num" "$pkg" "$desc"
    done <"$file"
    printf '\n'
}

# "1-3 7 s" -> package names on stdout
resolve_selection() {
    local file="$STATE/candidates.tsv" token a b i
    for token in $(echo "$1" | tr ',' ' '); do
        case "$token" in
            s|S) awk -F '\t' '$2=="Suggested" {print $3}' "$file" ;;
            *-*) a="${token%-*}"; b="${token#*-}"; i="$a"
                 while [ "$i" -le "$b" ]; do awk -F '\t' -v n="$i" '$1==n {print $3}' "$file"; i=$((i + 1)); done ;;
            *[!0-9]*) echo "$token" ;; # a package name
            *) awk -F '\t' -v n="$token" '$1==n {print $3}' "$file" ;;
        esac
    done | awk '!seen[$0]++'
}

remove_packages() { # remove_packages pkg...
    local pkg out removed=0 keep=""
    for pkg in "$@"; do
        if is_protected "$pkg"; then warn "$pkg is protected (lists/protected.txt) and will not be removed"; continue; fi
        if ! installed "$pkg"; then info "$pkg is not installed; skipped"; continue; fi
        keep="$keep $pkg"
    done
    # shellcheck disable=SC2086
    set -- $keep
    [ "$#" -gt 0 ] || { info "Nothing to remove; no apps removed."; return 0; }
    printf '\n  Will remove for the phone owner (restorable with: ./ride-setup.sh restore-apps):\n'
    for pkg in "$@"; do printf '    %s\n' "$pkg"; done
    confirm "  Remove these $# apps?" || { info "Cancelled; nothing removed."; return 0; }
    touch "$STATE/removed.txt"
    for pkg in "$@"; do
        out="$(sh_ pm uninstall -k --user 0 "$pkg" 2>&1 || true)"
        if echo "$out" | grep -q Success; then
            ok "removed $pkg"; removed=$((removed + 1))
            grep -qx "$pkg" "$STATE/removed.txt" || echo "$pkg" >>"$STATE/removed.txt"
        else
            warn "could not remove $pkg: $out"
        fi
    done
    ok "$removed app(s) removed. Reboot the phone, then check calls, Maps and music still work."
    return 0
}

cmd_debloat() {
    local mode=interactive show_all=0 selection=""
    while [ "$#" -gt 0 ]; do
        case "$1" in
            --list) mode=list ;;
            --all) show_all=1 ;;
            --suggested) mode=select; selection="$selection s" ;;
            --remove) shift; [ "$#" -gt 0 ] || die "--remove needs package names, e.g. --remove com.a,com.b"; mode=select; selection="$selection $1" ;;
            *) die "debloat: unknown option $1" ;;
        esac
        shift
    done
    need_device
    step "Apps that can be removed from $(sh_ getprop ro.product.model)"
    build_candidates "$show_all"
    print_candidates
    case "$mode" in
        list)
            info "Remove chosen apps with: ./ride-setup.sh debloat --remove <package,package,...>   (or --suggested)"
            return 0 ;;
        select)
            # shellcheck disable=SC2046
            remove_packages $(resolve_selection "$selection") ;;
        interactive)
            has_tty || { info "No terminal to ask in. Pick apps, then run: ./ride-setup.sh debloat --remove <package,...> --yes"; return 0; }
            local answer
            printf 'Type the numbers to remove (e.g. 1-5 9 12), "s" for all suggested, or press Enter to keep everything: '
            read -r answer </dev/tty || answer=""
            [ -n "$answer" ] || { info "Kept everything; no apps removed."; return 0; }
            # shellcheck disable=SC2046
            remove_packages $(resolve_selection "$answer") ;;
    esac
}

cmd_restore_apps() {
    need_device
    step "Restore removed apps"
    local list="$*" pkg
    if [ -z "$list" ]; then
        [ -s "$STATE/removed.txt" ] || { info "No removals recorded for this phone."; return 0; }
        list="$(cat "$STATE/removed.txt")"
    fi
    for pkg in $list; do
        if sh_ cmd package install-existing "$pkg" 2>&1 | grep -q -i "installed"; then
            ok "restored $pkg"
            [ -f "$STATE/removed.txt" ] && { grep -vx "$pkg" "$STATE/removed.txt" >"$STATE/removed.tmp" || true; mv "$STATE/removed.tmp" "$STATE/removed.txt"; }
        else
            warn "could not restore $pkg"
        fi
    done
    return 0
}

# ---------------------------------------------------------------- build

# The Gradle wrapper's own download can time out from Java on some networks; fetch it with curl instead.
ensure_gradle_dist() {
    local props="$REPO/gradle/wrapper/gradle-wrapper.properties" url name hash dir
    url="$(sed -n 's/^distributionUrl=//p' "$props" | sed 's/\\:/:/g')"
    [ -n "$url" ] || return 0
    command -v python3 >/dev/null 2>&1 && command -v curl >/dev/null 2>&1 || return 0
    name="$(basename "$url" .zip)"
    hash="$(python3 -I -c 'import hashlib,sys
n=int.from_bytes(hashlib.md5(sys.argv[1].encode()).digest(),"big");d="0123456789abcdefghijklmnopqrstuvwxyz";s=""
while n: n,r=divmod(n,36); s=d[r]+s
print(s)' "$url")"
    dir="${GRADLE_USER_HOME:-$HOME/.gradle}/wrapper/dists/$name/$hash"
    if ls "$dir"/*/bin/gradle >/dev/null 2>&1 || [ -f "$dir/$name.zip.ok" ]; then return 0; fi
    info "Fetching Gradle ($name) with curl"
    mkdir -p "$dir"
    curl -fsSL -o "$dir/$name.zip.part" "$url" || { warn "curl download failed; Gradle will try itself"; rm -f "$dir/$name.zip.part"; return 0; }
    local want got
    want="$(curl -fsSL "$url.sha256" 2>/dev/null || true)"
    got="$(shasum -a 256 "$dir/$name.zip.part" 2>/dev/null | cut -d' ' -f1 || sha256sum "$dir/$name.zip.part" | cut -d' ' -f1)"
    if [ -n "$want" ] && [ "$want" != "$got" ]; then warn "Gradle checksum mismatch; discarded"; rm -f "$dir/$name.zip.part"; return 0; fi
    mv "$dir/$name.zip.part" "$dir/$name.zip"
    ok "Gradle downloaded and verified"
}

# ---------------------------------------------------------------- wireless debugging (Android 11+)

# pair IP:PORT [CODE]: the address and six-digit code from "Pair device with pairing code" on the phone.
cmd_pair() {
    find_adb || die "adb not found. Install it: $(install_hint)"
    [ "$#" -ge 1 ] || die "usage: ./ride-setup.sh pair <ip:port> [code]   (from Wireless debugging > Pair device with pairing code)"
    step "Pair with the phone over Wi-Fi"
    local out
    if [ "$#" -ge 2 ]; then out="$("$ADB" pair "$1" "$2" 2>&1 || true)"; else out="$("$ADB" pair "$1" 2>&1 || true)"; fi
    echo "$out" | sed 's/^/  /'
    echo "$out" | grep -qi "successfully paired" || die "Pairing failed. The code and port change each time the pairing screen opens; open it again and use the new ones."
    ok "Paired. Now connect with the address on the Wireless debugging screen itself (a different port): ./ride-setup.sh connect <ip:port>"
}

# connect IP:PORT: the "IP address & Port" shown at the top of the Wireless debugging screen.
cmd_connect() {
    find_adb || die "adb not found. Install it: $(install_hint)"
    [ "$#" -ge 1 ] || die "usage: ./ride-setup.sh connect <ip:port>   (Wireless debugging > IP address & Port)"
    step "Connect to the phone over Wi-Fi"
    "$ADB" connect "$1" 2>&1 | sed 's/^/  /'
    [ "$("$ADB" -s "$1" get-state 2>/dev/null || true)" = "device" ] \
        || die "Not connected. Check the phone and computer are on the same Wi-Fi and Wireless debugging is still on (it turns off when Wi-Fi changes), then rerun."
    ok "Connected to $1. Other commands use it automatically while it's the only phone connected (otherwise add -s $1)."
}

cmd_build() {
    local tasks=":core:test :app:assembleDebug"
    [ "${1:-}" = "--skip-tests" ] && tasks=":app:assembleDebug"
    step "Build Ride Companion"
    find_jdk || die "JDK 17 not found. Install: $(install_hint)"
    find_sdk || die "Android SDK not found. Install: $(install_hint)"
    ok "JDK 17: $JDK"
    ok "Android SDK: $SDK"
    if [ ! -f "$REPO/local.properties" ]; then echo "sdk.dir=$SDK" >"$REPO/local.properties"; ok "wrote local.properties"; fi
    ensure_gradle_dist
    info "Running Gradle ($tasks). The first build downloads dependencies and takes a few minutes."
    # shellcheck disable=SC2086
    (cd "$REPO" && JAVA_HOME="$JDK" ./gradlew --console=plain -q $tasks) || die "Build failed (output above)."
    [ -f "$APK" ] || die "Build finished but $APK is missing."
    ok "Built ${APK#$REPO/}"
}

# ---------------------------------------------------------------- install

cmd_install() {
    while [ "$#" -gt 0 ]; do
        case "$1" in
            --apk) shift; [ "$#" -gt 0 ] || die "--apk needs a file"; APK="$1" ;;
            *) die "install: unknown option $1" ;;
        esac
        shift
    done
    need_device
    step "Install Ride Companion on $(sh_ getprop ro.product.model)"
    [ -f "$APK" ] || die "No app built yet. Run: ./ride-setup.sh build"
    [ "$SDK_INT" -ge 28 ] || die "This phone runs API $SDK_INT; Ride Companion needs Android 9 (API 28) or newer."
    installed "$MAPS_PKG" || warn "Google Maps is not installed. Ride Companion opens Maps for everything: install it from the Play Store."

    info "Installing (if the phone asks to scan or 'Install anyway', accept on the phone)"
    adb_ install -r -g "$APK" >/dev/null || die "Install failed. On Xiaomi phones also enable 'Install via USB' in Developer options."
    ok "Installed"

    local p
    for p in $RUNTIME_PERMS; do sh_ pm grant "$PKG" "android.permission.$p" >/dev/null 2>&1 || true; done
    ok "Phone, contacts, location and notification permissions granted"
    sh_ appops set "$PKG" SYSTEM_ALERT_WINDOW allow
    ok "Allowed to draw the panel over Google Maps"
    sh_ cmd notification allow_listener "$LISTENER" >/dev/null 2>&1 || true
    # The setting can take a moment to show up right after an install.
    local tries=0
    until sh_ settings get secure enabled_notification_listeners | grep -q "$PKG" || [ "$tries" -ge 5 ]; do
        sleep 1; tries=$((tries + 1))
    done
    if sh_ settings get secure enabled_notification_listeners | grep -q "$PKG"; then ok "Notification access on (music control, Maps' next turn)";
    else warn "Could not turn on notification access: Settings > Notifications > Device & app notifications > Ride Companion"; fi
    sh_ dumpsys deviceidle whitelist +"$PKG" >/dev/null 2>&1 || true
    sh_ cmd appops set "$PKG" RUN_ANY_IN_BACKGROUND allow >/dev/null 2>&1 || true
    ok "Excluded from battery optimisation"

    # Ride Companion is a normal app (the phone keeps its own home screen). Older versions were the home screen.
    if sh_ cmd role get-role-holders android.app.role.HOME 2>/dev/null | grep -q "$PKG"; then
        sh_ cmd role remove-role-holder android.app.role.HOME "$PKG" >/dev/null 2>&1 || true
        ok "The phone's own home screen is back (an older Ride Companion had replaced it)"
    fi
    ok "Open it from its app icon, or run: ./ride-setup.sh start"
    return 0
}

# ---------------------------------------------------------------- configure (places, favourites, safety)

cmd_configure() {
    local home="" office="" safety="" favs="" fav_count=0
    while [ "$#" -gt 0 ]; do
        case "$1" in
            --home) shift; home="${1:-}" ;;
            --office) shift; office="${1:-}" ;;
            --favourite|--favorite) shift
                case "${1:-}" in *:*) ;; *) die "--favourite takes \"Name:number\"" ;; esac
                fav_count=$((fav_count + 1)); [ "$fav_count" -le 3 ] || die "Up to 3 favourites."
                favs="$favs${favs:+
}${1%%:*}|${1#*:}" ;;
            --safety) shift; case "${1:-}" in off|gentle|strict) safety="$(echo "$1" | tr 'a-z' 'A-Z')" ;; *) die "--safety is off, gentle or strict" ;; esac ;;
            *) die "configure: unknown option $1" ;;
        esac
        shift
    done
    [ -n "$home$office$safety$favs" ] || die "Nothing to set. Example: configure --home \"MG Road, Bengaluru\" --favourite \"Mom:+919800000000\""
    command -v python3 >/dev/null 2>&1 || die "configure needs python3 on the computer."
    need_device
    installed "$PKG" || die "Ride Companion is not installed. Run: install"
    step "Configure Ride Companion"
    sh_ am force-stop "$PKG"
    local current="$STATE/ride_settings.xml" updated="$STATE/ride_settings.new.xml"
    sh_ run-as "$PKG" cat shared_prefs/ride_settings.xml >"$current" 2>/dev/null || true
    grep -q '<map' "$current" 2>/dev/null || echo '<map />' >"$current"
    python3 -I - "$current" "$updated" "$home" "$office" "$safety" "$favs" <<'PY'
import sys, xml.etree.ElementTree as ET
src, dst, home, office, safety, favs = sys.argv[1:7]
root = ET.parse(src).getroot()
def put(tag, name, value):
    for el in list(root):
        if el.get("name") == name: root.remove(el)
    el = ET.SubElement(root, tag, {"name": name})
    if tag == "boolean": el.set("value", value)
    else: el.text = value
if home: put("string", "home", home)
if office: put("string", "office", office)
if safety: put("string", "safety", safety)
if favs: put("string", "favourites", favs)
put("boolean", "setup_done", "true")
ET.ElementTree(root).write(dst, encoding="utf-8", xml_declaration=True)
PY
    adb_ push "$updated" /data/local/tmp/ride_settings.xml >/dev/null 2>&1 || die "Could not copy settings to the phone."
    # adb joins shell arguments into one line, so keep each device command simple (no quoted sh -c).
    sh_ run-as "$PKG" mkdir -p shared_prefs >/dev/null 2>&1 || true
    sh_ run-as "$PKG" cp /data/local/tmp/ride_settings.xml shared_prefs/ride_settings.xml \
        || die "Could not write settings (run-as needs the debug build from this repo)."
    sh_ rm -f /data/local/tmp/ride_settings.xml
    rm -f "$current" "$updated" # the rider's addresses and numbers don't stay on the computer
    [ -n "$home" ] && ok "Home set"
    [ -n "$office" ] && ok "Office set"
    [ -n "$favs" ] && ok "$fav_count favourite(s) set (hold a favourite on the panel to call)"
    [ -n "$safety" ] && ok "Safety lock: $safety"
    info "Start the ride again to load them: ./ride-setup.sh start"
    return 0
}

# ---------------------------------------------------------------- tune (screen, bars, animations)

backup_setting() { # backup_setting <namespace> <key>  (only the first time, so reruns keep the true originals)
    grep -q "^$1 $2 " "$STATE/settings-backup.txt" 2>/dev/null && return 0
    echo "$1 $2 $(sh_ settings get "$1" "$2")" >>"$STATE/settings-backup.txt"
}

put_setting() { backup_setting "$1" "$2"; sh_ settings put "$1" "$2" "$3"; }

cmd_tune() {
    local navbar=1 statusbar=1
    while [ "$#" -gt 0 ]; do
        case "$1" in
            --keep-navbar) navbar=0 ;;
            --keep-statusbar) statusbar=0 ;;
            *) die "tune: unknown option $1" ;;
        esac
        shift
    done
    need_device
    step "Tune the phone for riding"
    put_setting system screen_off_timeout 1800000
    put_setting global stay_on_while_plugged_in 7
    ok "Screen stays on while powered; 30 min timeout otherwise"
    put_setting global window_animation_scale 0.5
    put_setting global transition_animation_scale 0.5
    put_setting global animator_duration_scale 0.5
    ok "Animations at 0.5x"

    # Google Maps shrinks into a floating window when you switch away mid-navigation, covering Ride Companion's
    # buttons. Ride Companion's MAP button brings Maps back instead.
    grep -q '^appop ' "$STATE/settings-backup.txt" 2>/dev/null ||
        echo "appop $MAPS_PKG PICTURE_IN_PICTURE $(sh_ appops get "$MAPS_PKG" PICTURE_IN_PICTURE | sed -n 's/^PICTURE_IN_PICTURE: \([a-z]*\).*/\1/p')" >>"$STATE/settings-backup.txt"
    sh_ appops set "$MAPS_PKG" PICTURE_IN_PICTURE ignore >/dev/null 2>&1 && ok "Google Maps' floating mini-map turned off" || true

    if [ "$navbar" = 1 ]; then
        local overlays
        overlays="$(sh_ cmd overlay list 2>/dev/null | grep navbar || true)"
        if echo "$overlays" | grep -q 'navbar.gestural'; then
            grep -q '^overlay ' "$STATE/settings-backup.txt" 2>/dev/null ||
                echo "overlay $(echo "$overlays" | grep '\[x\]' | awk '{print $2}' | tr '\n' ' ')" >>"$STATE/settings-backup.txt"
            sh_ cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural
            if echo "$overlays" | grep -q 'navbar.hidegestural'; then
                sh_ cmd overlay enable com.android.internal.systemui.navbar.hidegestural >/dev/null 2>&1 || true
                ok "Navigation bar hidden (gesture navigation: swipe up from the bottom for Home, in from a side for Back)"
            else
                ok "Gesture navigation on (this phone keeps a thin gesture line at the bottom)"
            fi
        else
            warn "This phone has no gesture navigation overlay; navigation bar left as is"
        fi
    fi

    if [ "$statusbar" = 1 ]; then
        put_setting secure icon_blacklist "$STATUS_ICONS"
        ok "Status bar clock and system icons hidden"
        cmd_statusbar_quiet
    fi
    return 0
}

cmd_statusbar_quiet() {
    if sh_ cmd statusbar send-disable-flag notification-icons >/dev/null 2>&1; then
        ok "Notification icons hidden (until the next reboot: run 'statusbar' after each power-on)"
    else
        warn "This Android version cannot hide notification icons from ADB"
    fi
}

cmd_statusbar() { need_device; step "Hide notification icons"; cmd_statusbar_quiet; }

cmd_untune() {
    need_device
    step "Restore the phone's original settings"
    local file="$STATE/settings-backup.txt" ns key value
    [ -f "$file" ] || { info "No saved settings for this phone; nothing to restore."; return 0; }
    while read -r ns key value; do
        if [ "$ns" = appop ]; then
            local mode="${value#PICTURE_IN_PICTURE}"; mode="${mode# }"
            sh_ appops set "$key" PICTURE_IN_PICTURE "${mode:-default}" >/dev/null 2>&1 || true
            ok "Google Maps' floating mini-map restored"
        elif [ "$ns" = overlay ]; then
            echo " $key $value " | grep -q 'navbar.hidegestural' || sh_ cmd overlay disable com.android.internal.systemui.navbar.hidegestural >/dev/null 2>&1 || true
            local original
            original="$(echo "$key $value" | tr ' ' '\n' | grep 'navbar\.' | grep -v hidegestural | head -1)"
            [ -n "$original" ] && sh_ cmd overlay enable-exclusive --category "$original" >/dev/null 2>&1 || true
            ok "Navigation bar restored"
        elif [ "$value" = null ] || [ -z "$value" ]; then
            sh_ settings delete "$ns" "$key" >/dev/null; ok "$key reset"
        else
            sh_ settings put "$ns" "$key" "$value"; ok "$key = $value"
        fi
    done <"$file"
    sh_ cmd statusbar send-disable-flag none >/dev/null 2>&1 || true
    mv "$file" "$file.restored" # kept for reference; the next 'tune' records fresh originals
    ok "Done"
}

# ---------------------------------------------------------------- start, uninstall, all

focused() { sh_ dumpsys window | grep -m1 'mCurrentFocus' || true; }

cmd_start() {
    need_device
    step "Start the ride"
    installed "$PKG" || die "Ride Companion is not installed. Run: install"
    local try
    for try in 1 2; do
        # start_ride: open Ride Companion and start a ride straight away.
        sh_ am start -n "$ACTIVITY" --ez start_ride true >/dev/null
        sleep 4
        # Right after the app was restarted (install, configure) the first launch can stop at the setup screen.
        if focused | grep -q "$MAPS_PKG"; then
            ok "Ride Companion started: Google Maps is in front with the panel handle on the left edge (landscape)."
            return 0
        fi
    done
    if focused | grep -q "$PKG"; then
        warn "Ride Companion is open but did not start the ride: something is still missing on its screen (a permission, or setup). Finish it on the phone and tap Start riding."
    else
        warn "Started, but Google Maps is not in front. Press Home on the phone."
    fi
    return 0
}

cmd_uninstall() {
    need_device
    step "Uninstall Ride Companion"
    confirm "  Remove Ride Companion from the phone? (settings changed by 'tune' are restored separately with 'untune')" || return 0
    adb_ uninstall "$PKG" >/dev/null && ok "Uninstalled." || warn "Was not installed."
}

cmd_all() {
    local skip_tests=""
    [ "${1:-}" = "--skip-tests" ] && skip_tests="--skip-tests"
    cmd_doctor
    step "Remove preinstalled apps?"
    if has_tty && [ "$ASSUME_YES" -eq 0 ]; then
        if confirm "  Do you want to remove unneeded apps from the phone first? You pick which ones."; then cmd_debloat; else info "Skipped; nothing removed."; fi
    else
        info "Skipped (pick apps separately: ./ride-setup.sh debloat --list, then debloat --remove ...)"
    fi
    cmd_build $skip_tests
    cmd_install
    cmd_tune
    cmd_start
    step "Next"
    info "Set Home, Office and up to 3 favourites on Ride Companion's screen (open it from its app icon),"
    info "or from here: ./ride-setup.sh configure --home \"...\" --office \"...\" --favourite \"Name:number\""
    info "After every reboot of the phone, run: ./ride-setup.sh statusbar"
}

usage() {
    cat <<'EOF'
Usage: ./ride-setup.sh [-s SERIAL] [--yes] <command> [options]

  all [--skip-tests]       doctor, optional debloat (asks), build, install, tune, start
  doctor                   check the computer (adb, JDK 17, Android SDK) and the phone
  pair IP:PORT [CODE]      wireless debugging: pair with the code shown on the phone (Android 11+)
  connect IP:PORT          wireless debugging: connect to the phone after pairing
  debloat                  list removable apps and ask which to remove (needs a terminal)
    --list [--all]         only list them (--all adds every other non-protected system app)
    --remove a,b,c         remove exactly these packages (asks to confirm unless --yes)
    --suggested            remove every app in the "Suggested" group (asks unless --yes)
  restore-apps [pkg ...]   put back apps removed by debloat (all of them if none named)
  build [--skip-tests]     build the app from this repo (JDK 17 + Android SDK)
  install [--apk FILE]     install the app and grant its permissions (default: the debug build;
                           --apk installs another, e.g. a release APK)
  configure ...            set places and favourites: --home TEXT --office TEXT
                           --favourite "Name:number" (up to 3) --safety off|gentle|strict
  tune [--keep-navbar] [--keep-statusbar]
                           screen timeout, animations, hide navigation bar and status icons
  statusbar                hide notification icons again (needed after every phone reboot)
  untune                   restore every setting 'tune' changed
  start                    start the ride (Google Maps with the panel handle)
  uninstall                remove the app

  -s SERIAL                which phone, when several are connected (or set ANDROID_SERIAL)
  --yes                    don't ask; for agents, only after the rider agreed in chat
EOF
}

main() {
    while [ "$#" -gt 0 ]; do
        case "$1" in
            -s) shift; SERIAL="${1:-}"; [ -n "$SERIAL" ] || die "-s needs a serial" ;;
            -y|--yes) ASSUME_YES=1 ;;
            -h|--help|help) usage; exit 0 ;;
            -*) die "unknown option $1 (see ./ride-setup.sh help)" ;;
            *) break ;;
        esac
        shift
    done
    [ "$#" -gt 0 ] || { usage; exit 1; }
    local cmd="$1"; shift
    # Allow --yes after the command too.
    local args=() a
    for a in "$@"; do case "$a" in -y|--yes) ASSUME_YES=1 ;; *) args+=("$a") ;; esac; done
    set -- ${args[@]+"${args[@]}"}
    case "$cmd" in
        all) cmd_all "$@" ;;
        doctor) cmd_doctor ;;
        pair) cmd_pair "$@" ;;
        connect) cmd_connect "$@" ;;
        debloat) cmd_debloat "$@" ;;
        restore-apps) cmd_restore_apps "$@" ;;
        build) cmd_build "$@" ;;
        install) cmd_install "$@" ;;
        configure) cmd_configure "$@" ;;
        tune) cmd_tune "$@" ;;
        statusbar) cmd_statusbar ;;
        untune) cmd_untune ;;
        start) cmd_start ;;
        uninstall) cmd_uninstall ;;
        *) die "unknown command '$cmd' (see ./ride-setup.sh help)" ;;
    esac
}

main "$@"
