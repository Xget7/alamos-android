#!/usr/bin/env bash
# Apply the light alamOS theme to the running flagship guest. Safe to rerun.
#
#   tools/graphene/apply-flagship-look.sh emulator-5570
#
# 1. Light mode (cmd uimode night no; stored in Settings.Secure ui_night_mode).
# 2. Apply the factory wallpaper to home and lock.
# 3. Set the monochrome system palette. A neutral wallpaper can yield a fallback seed.
# 4. Launcher3 themed icons (its grid_control provider; needs the userdebug su).
# 5. The image's own Pixel 8 emulation overlays, so Android knows the rounded corners, camera
#    hole and status bar height of the blue Pixel 8 frame launch-mac.py draws. They change
#    only cutout and corner geometry, never resolution or density.
#
# Everything persists across reboots. Only the flagship AVD is accepted.
set -euo pipefail

serial=${1:?usage: $0 <adb serial>}
here=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$here/../.." && pwd)
wallpaper="$root/os/vendor/alamos/overlay/frameworks/base/core/res/res/drawable-nodpi/default_wallpaper.png"
apk="$root/.build/graphene-mac/look/alamos-look.apk"
helper=app.alamos.look/.SetWallpaper
adb=(adb -s "$serial")

avd=$("${adb[@]}" shell getprop ro.boot.qemu.avd_name | tr -d '\r')
if [[ $avd != blue_graphene_flagship ]]; then
    echo "Refusing: $serial runs AVD '$avd', not blue_graphene_flagship" >&2
    exit 1
fi
if [[ $("${adb[@]}" shell getprop sys.boot_completed | tr -d '\r') != 1 ]]; then
    echo "Refusing: $serial has not finished booting" >&2
    exit 1
fi

echo '1/5 Light mode'
"${adb[@]}" shell cmd uimode night no

echo '2/5 Wallpaper'
python3 "$here/look/setter/build.py" >/dev/null
"${adb[@]}" install -r "$apk" >/dev/null
want=$(shasum -a 256 "$wallpaper" | cut -d' ' -f1)
wallpaper_hash() {
    "${adb[@]}" shell su 0 sha256sum /data/system/users/0/wallpaper_orig 2>/dev/null \
        | cut -d' ' -f1 || true
}
wallpaper_colour() {
    "${adb[@]}" shell am instrument -w -r -e query true "$helper" | tr -d '\r' \
        | sed -n 's/^INSTRUMENTATION_RESULT: primary_color=//p'
}
if [[ $(wallpaper_hash) == "$want" ]]; then
    echo '    already set'
else
    result=$("${adb[@]}" shell am instrument -w -r "$helper" | tr -d '\r')
    if [[ $result != *'INSTRUMENTATION_CODE: -1'* ]]; then
        echo "Wallpaper helper failed:" >&2
        echo "$result" >&2
        exit 1
    fi
    sleep 2
fi

echo '3/5 Monochrome system colours'
# Keep other style choices when applying the monochrome palette.
style=$("${adb[@]}" shell settings get secure theme_customization_overlay_packages | python3 -c 'import json,sys; v=json.load(sys.stdin) or {}; v["android.theme.customization.theme_style"]="MONOCHROMATIC"; print(json.dumps(v,separators=(",",":")))')
"${adb[@]}" shell settings put secure theme_customization_overlay_packages "'$style'"
echo '4/5 Full-colour app icons'
"${adb[@]}" shell su 0 content update --uri content://com.android.launcher3.grid_control/icon_themed \
    --bind boolean_value:b:false

echo '5/5 Pixel 8 display geometry'
overlays='com.android.internal.emulation.pixel_8 com.android.systemui.emulation.pixel_8'
for overlay in $overlays; do
    "${adb[@]}" shell cmd overlay enable "$overlay"
done

# Verify the state rather than trusting the commands.
night=$("${adb[@]}" shell cmd uimode night | tr -d '\r')
primary=$(wallpaper_colour)
accent=$("${adb[@]}" shell cmd overlay lookup android android:color/system_accent1_500 | tr -d '\r' | awk '{print $NF}')
icons=$("${adb[@]}" shell su 0 content query \
    --uri content://com.android.launcher3.grid_control/icon_themed | tr -d '\r')
echo "    $night; wallpaper colour $primary; accent $accent; themed icons: $icons"
status=0
[[ $night == 'Night mode: no' ]] || { echo 'FAIL: not light mode' >&2; status=1; }
[[ $(wallpaper_hash) == "$want" ]] || { echo 'FAIL: wallpaper bytes differ' >&2; status=1; }
if ! [[ $accent =~ ^#ff([0-9a-f]{2})([0-9a-f]{2})([0-9a-f]{2})$ ]] || [[ ${BASH_REMATCH[1]} != "${BASH_REMATCH[2]}" || ${BASH_REMATCH[1]} != "${BASH_REMATCH[3]}" ]]; then
    echo 'FAIL: the resolved system accent is not neutral' >&2
    status=1
fi
[[ $icons == *'boolean_value=0'* ]] || { echo 'FAIL: themed icons still on' >&2; status=1; }
enabled=$("${adb[@]}" shell cmd overlay list | tr -d '\r')
for overlay in $overlays; do
    [[ $enabled == *"[x] $overlay"* ]] || { echo "FAIL: $overlay not enabled" >&2; status=1; }
done
[[ $("${adb[@]}" shell wm size | tr -d '\r') == 'Physical size: 1080x2400' \
    && $("${adb[@]}" shell wm density | tr -d '\r') == 'Physical density: 420' ]] \
    || { echo 'FAIL: display is no longer 1080x2400 at 420 dpi' >&2; status=1; }
[[ $status == 0 ]] && echo 'Flagship look applied.'
exit $status
