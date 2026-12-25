#!/bin/sh
# Installs the release APK on the running emulator and checks that it starts. Shrinking can break an app that passes
# its unit tests, as those run the unshrunk code.
set -eu
out=${1:-smoke}
mkdir -p "$out"
adb install app/build/outputs/apk/release/app-release.apk
adb logcat -c
adb shell am start -W -n com.mwalczak.garden/.MainActivity

screen() { adb exec-out uiautomator dump /dev/tty 2>/dev/null | tr '>' '\n'; }
tap() {
  bounds=$(screen | grep "$1" | sed 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/' | head -n 1)
  echo "Tapping $1 at $bounds"
  [ -n "$bounds" ] || return 1
  set -- $bounds
  adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2))
}
for i in 1 2 3 4 5 6 7 8 9 10; do
  now=$(screen)
  case $now in
    *'Zaloguj się przez Google'*) started=yes; break ;;
    # The emulator's own apps can hang while it starts, and Android says so over our app. If ours hangs, closing it
    # fails the check.
    *'"Close app"'*) adb exec-out screencap -p > "$out/hung-$i.png"; tap '"Close app"' || true ;;
  esac
  sleep 3
done
adb exec-out screencap -p > "$out/start.png"
adb logcat -d -s AndroidRuntime:E GardenApp:V > "$out/log.txt"
[ -n "${started:-}" ] || { cat "$out/log.txt"; echo "The app did not show its sign-in screen"; exit 1; }

# Signing in asks the API for the client ID and then Google. Without an account it can't succeed, but must not crash.
tap 'Zaloguj się przez Google'
sleep 12
adb exec-out screencap -p > "$out/sign-in.png"
adb logcat -d -s AndroidRuntime:E > "$out/log.txt"
if grep -q 'Process: com.mwalczak.garden' "$out/log.txt"; then cat "$out/log.txt"; exit 1; fi
adb shell pidof com.mwalczak.garden
