#!/usr/bin/env bash
set -Eeuo pipefail
PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
APK="$PROJECT_DIR/app/build/outputs/apk/debug/app-debug.apk"
ADB="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Android/Sdk}}/platform-tools/adb"

if [[ ! -f "$APK" ]]; then
  echo "APK introuvable. Lance d'abord ./build-linux.sh" >&2
  exit 1
fi
if [[ ! -x "$ADB" ]]; then
  if command -v adb >/dev/null 2>&1; then ADB="$(command -v adb)"; else
    echo "ADB introuvable. Lance ./setup-linux.sh ou installe Android platform-tools." >&2
    exit 1
  fi
fi

"$ADB" start-server
printf "\nVérifie que le débogage USB est activé sur ton Pixel et accepte l'autorisation RSA.\n\n"
"$ADB" devices
"$ADB" install -r "$APK"
echo "Installation terminée."
