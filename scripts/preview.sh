#!/usr/bin/env bash
# See a change, the quickest way that shows what's needed. Rules: AGENTS.md.
#
#   scripts/preview.sh shots [screen] draw every screen, or one, on the JVM (no device)
#   scripts/preview.sh phone          install on the connected phone, open it, screenshot it
#   scripts/preview.sh phone-shot     screenshot the phone as it is now
#   scripts/preview.sh phone-log      the app's log since it was last opened
set -euo pipefail
cd "$(dirname "$0")/.."

export JAVA_HOME="${JAVA_HOME_21:-/usr/lib/jvm/java-21-openjdk-amd64}"
[ -d "$JAVA_HOME" ] || unset JAVA_HOME   # elsewhere (CI, cloud) Gradle finds a JDK itself

PKG=io.github.sebbejohansson.yggdrasil.debug
ADB="${ANDROID_HOME:-$HOME/Android/Sdk}/platform-tools/adb"
command -v adb >/dev/null 2>&1 && [ ! -x "$ADB" ] && ADB=adb
OUT=app/build/preview
mkdir -p "$OUT"

need_phone() {
  if [ ! -x "$ADB" ] && ! command -v "$ADB" >/dev/null 2>&1; then
    echo "No adb here: use 'shots' instead." >&2; exit 2
  fi
  if ! "$ADB" get-state >/dev/null 2>&1; then
    echo "No phone connected. Use 'shots', or ask the user to turn on Wireless debugging and run: $ADB connect <ip:port>" >&2
    exit 2
  fi
}

phone_shot() {
  sleep "${1:-0}"
  # Only ever capture Ygg Dev: the phone is the user's own, and anything
  # else on screen (messages, other apps) is theirs.
  if ! "$ADB" shell dumpsys activity activities | grep -E 'topResumedActivity|mResumedActivity' | grep -q "$PKG/"; then
    rm -f "$OUT/phone.png"
    echo "Ygg Dev isn't on screen, so no screenshot was taken. Run 'phone' to open it." >&2
    exit 3
  fi
  "$ADB" exec-out screencap -p > "$OUT/phone.png"
  echo "$OUT/phone.png"
}

case "${1:-}" in
  shots)
    # shots            every screen
    # shots alerts     one screen: a test name in ScreenshotTest (ask, alerts,
    #                  messages, phoneTab, jobsTab, huginnTab, memory, chats,
    #                  chat, settings, tree, runes, boot, focusStrip, focusRecap,
#                  health, promisesTab, today, performance, code), or home / aurora / review / models
    case "${2:-}" in
      "")     filter=(--tests '*ScreenshotTest') ;;
      home)   filter=(--tests '*.HomeScreenshotTest') ;;
      aurora) filter=(--tests '*.AuroraScreenshotTest') ;;
      review) filter=(--tests '*.ReviewScreenshotTest') ;;
      models) filter=(--tests '*.ModelsScreenshotTest') ;;
      *)      filter=(--tests "*.ScreenshotTest.$2") ;;
    esac
    start=$(date +%s)
    ./gradlew :app:testDebugUnitTest "${filter[@]}" --rerun -q
    find app/build/screenshots -name '*.png' -newermt "@$start" | sort
    ;;
  phone)
    need_phone
    ./gradlew :app:installDebug -q
    "$ADB" logcat -c
    "$ADB" shell am force-stop "$PKG"
    "$ADB" shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null
    phone_shot 4
    ;;
  phone-shot)
    need_phone
    phone_shot
    ;;
  phone-log)
    need_phone
    pid=$("$ADB" shell pidof "$PKG" || true)
    if [ -n "$pid" ]; then "$ADB" logcat -d --pid="$pid"; else "$ADB" logcat -d -s AndroidRuntime:E; fi
    ;;
  *)
    sed -n '2,7p' "$0" | sed 's/^# \{0,1\}//'
    exit 1
    ;;
esac
