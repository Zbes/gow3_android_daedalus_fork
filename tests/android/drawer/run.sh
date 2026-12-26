#!/usr/bin/env bash
# Run in the disposable Android 14 CI emulator, from the repository root.
set -euo pipefail
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:?Android SDK required}}"
bt="$sdk/build-tools/36.0.0"
jar="$sdk/platforms/android-36/android.jar"
adb="$sdk/platform-tools/adb"
d=tests/android/drawer
app=ro.cobrabm.drawerfixture
activity=ro.cobrabm.fexdroid.DrawerProbe
source_dir=android-launcher/app/src/main/java/ro/cobrabm/fexdroid

# The production app is never launched or modified.
[[ "$("$adb" -e get-serialno)" == emulator-* ]]
test "$("$adb" -e shell getprop ro.build.version.sdk | tr -d '\r')" = 34
if "$adb" -e shell pm path "$app" | grep -q '^package:'; then
    echo 'Drawer fixture already installed' >&2
    exit 1
fi
work="$(mktemp -d)"
installed=false
cleanup() {
    if "$installed"; then "$adb" -e uninstall "$app" >/dev/null || true; fi
    rm -rf -- "$work"
}
trap cleanup EXIT
mkdir "$work/classes" "$work/dex"
javac --release 11 -encoding UTF-8 -classpath "$jar" -d "$work/classes" \
    "$source_dir/GameKeepAlive.java" "$source_dir/DrawerScrollView.java" "$d/DrawerProbe.java" "$source_dir/GameSuspension.java" "$source_dir/GameResumePrompt.java" "$d/PauseProbe.java"
"$bt/d8" --min-api 30 --lib "$jar" --output "$work/dex" "$work/classes"/ro/cobrabm/fexdroid/*.class
"$bt/aapt2" link -I "$jar" --manifest "$d/AndroidManifest.xml" -o "$work/unsigned.apk"
zip -qj "$work/unsigned.apk" "$work/dex/classes.dex"
"$bt/zipalign" -f 4 "$work/unsigned.apk" "$work/aligned.apk"
keytool -genkeypair -keystore "$work/test.p12" -alias fixture -keyalg RSA -keysize 2048 \
    -storepass fixture -keypass fixture -validity 1 -dname "CN=Disposable drawer test" -noprompt
"$bt/apksigner" sign --ks "$work/test.p12" --ks-pass pass:fixture \
    --out "$work/probe.apk" "$work/aligned.apk"
"$adb" -e install "$work/probe.apk"
installed=true
"$adb" -e shell cmd uimode night no
"$adb" -e shell pm grant "$app" android.permission.POST_NOTIFICATIONS
"$adb" -e shell am start -W -n "$app/$activity"
pid="$("$adb" -e shell pidof "$app" | tr -d '\r')"
test -n "$pid"
expect() {
    for tick in {1..25}; do
        "$adb" -e logcat -d --pid="$pid" -s DrawerProbe:I PauseProbe:I GameSuspension:I GameKeepAlive:I AndroidRuntime:E > "$work/check.log"
        if grep -q 'FATAL EXCEPTION' "$work/check.log"; then break; fi
        if grep -Fq "PASS: $1" "$work/check.log"; then return 0; fi
        if ((tick == 5)) && "$adb" -e shell dumpsys window | grep 'mCurrentFocus=.*Application Not Responding: com.google.android.apps.nexuslauncher' >/dev/null; then
            "$adb" -e shell am force-stop com.google.android.apps.nexuslauncher
        fi
        sleep 1
    done
    "$adb" -e shell dumpsys window | grep -E "mCurrentFocus|mFocusedApp" || true
    "$adb" -e logcat -d -b events | grep -E 'wm_(relaunch|create_activity|resume|restart|new_intent|stop_activity|finish|pause)|configuration_changed' | tail -50 || true
    "$adb" -e shell dumpsys activity services "$app" | head -60 || true
    cat "$work/check.log"
    echo "Missing fixture result: $1" >&2
    exit 1
}
expect 'Android drawer'
pause="$app/ro.cobrabm.fexdroid.PauseProbe"
"$adb" -e shell am start -W --activity-single-top -n "$pause"
expect 'late attachment'
expect 'touch, PS and Xbox glyphs'
expect 'notification returned to the same session'
capture_prompt() {
    if [[ "${RESUME_PREVIEW:-0}" = 1 ]]; then
        "$adb" -e exec-out screencap -p > "$work/resume-$1.png"
        python3 - "$work/resume-$1.png" <<'PY'
from PIL import Image
import io,base64,sys
im=Image.open(sys.argv[1]).convert("RGB")
im.thumbnail((960,600))
b=io.BytesIO()
im.save(b,format="JPEG",quality=90)
data=base64.b64encode(b.getvalue()).decode()
for n in range(0,len(data),4000):
    print("RESUME_PREVIEW",sys.argv[1].split("/")[-1],data[n:n+4000])
PY
    fi
}
"$adb" -e shell input keyevent KEYCODE_HOME
expect 'stopped 1'
"$adb" -e shell am start -W --activity-single-top -n "$pause"
expect 'awaiting confirmation 1'
capture_prompt pad
"$adb" -e shell input keyevent KEYCODE_BUTTON_B
expect 'B ignored 1'
"$adb" -e shell input keyevent KEYCODE_BUTTON_A
expect 'resumed 1 via A'
"$adb" -e shell input keyevent KEYCODE_SLEEP
expect 'stopped 2'
"$adb" -e shell dumpsys battery unplug
"$adb" -e shell dumpsys deviceidle force-idle
"$adb" -e shell dumpsys deviceidle get deep | grep -w IDLE
sleep 60
"$adb" -e shell cmd uimode night yes
sleep 60
test "$pid" = "$("$adb" -e shell pidof "$app" | tr -d '\r')"
"$adb" -e shell dumpsys activity services "$app" | grep -F 'isForeground=true'
"$adb" -e shell dumpsys deviceidle unforce
"$adb" -e shell dumpsys battery reset
echo "PASS: original PID and foreground service after 120 seconds, forced Doze and night mode"
"$adb" -e shell input keyevent KEYCODE_WAKEUP
"$adb" -e shell wm dismiss-keyguard
expect 'awaiting confirmation 2'
expect 'same child survived night mode change'
capture_prompt ps
# Touching the dimmed background must not resume the game.
"$adb" -e shell input tap 40 180
"$adb" -e shell input keyevent KEYCODE_BUTTON_B
expect 'B ignored 2'
read -r x y < <(awk '/CrossCenter/ {x=$(NF-1);y=$NF} END {print x,y}' "$work/check.log" | tr -d '\r')
[[ "$x" =~ ^[0-9]+$ && "$y" =~ ^[0-9]+$ ]]
"$adb" -e shell input tap "$x" "$y"
expect 'resumed 2 via tap'
expect 'stopped child cleaned up'
expect 'session notification removed'
cat "$work/check.log"
