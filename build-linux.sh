#!/usr/bin/env bash
set -Eeuo pipefail

PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
GRADLE_VERSION="8.13"
CACHE_ROOT="${XDG_CACHE_HOME:-$HOME/.cache}/webappmanager"
GRADLE_HOME_LOCAL="$CACHE_ROOT/gradle-$GRADLE_VERSION"
GRADLE_ZIP="$CACHE_ROOT/gradle-$GRADLE_VERSION-bin.zip"

say() { printf '\n\033[1;36m%s\033[0m\n' "$*"; }
die() { printf '\nERREUR: %s\n' "$*" >&2; exit 1; }

if [[ -z "${JAVA_HOME:-}" ]]; then
  if command -v java >/dev/null 2>&1; then
    JAVA_REAL="$(readlink -f "$(command -v java)")"
    export JAVA_HOME="$(dirname "$(dirname "$JAVA_REAL")")"
  else
    die "Java absent. Lance ./setup-linux.sh."
  fi
fi
[[ -x "$JAVA_HOME/bin/java" && -x "$JAVA_HOME/bin/javac" ]] || die "JAVA_HOME doit pointer vers un JDK complet : $JAVA_HOME"
JAVA_MAJOR="$("$JAVA_HOME/bin/java" -version 2>&1 | awk -F '"' '/version/ {split($2,v,"."); if (v[1]=="1") print v[2]; else print v[1]; exit}')"
[[ "$JAVA_MAJOR" == "17" || "$JAVA_MAJOR" == "21" ]] || die "JDK 17 ou 21 requis. Version détectée : ${JAVA_MAJOR:-inconnue}."
say "Java $JAVA_MAJOR détecté : compatible avec cette configuration Gradle/Android."

if [[ -z "${ANDROID_SDK_ROOT:-}" ]]; then
  if [[ -n "${ANDROID_HOME:-}" ]]; then
    export ANDROID_SDK_ROOT="$ANDROID_HOME"
  elif [[ -d "$HOME/Android/Sdk" ]]; then
    export ANDROID_SDK_ROOT="$HOME/Android/Sdk"
  elif [[ -d "$HOME/.local/share/android-sdk" ]]; then
    export ANDROID_SDK_ROOT="$HOME/.local/share/android-sdk"
  else
    die "Android SDK introuvable. Lance ./setup-linux.sh ou définis ANDROID_SDK_ROOT."
  fi
fi
export ANDROID_HOME="$ANDROID_SDK_ROOT"
[[ -f "$ANDROID_SDK_ROOT/platforms/android-36/android.jar" ]] || die "Android SDK Platform 36 absent. Lance ./setup-linux.sh."

if ! command -v curl >/dev/null 2>&1 || ! command -v unzip >/dev/null 2>&1; then
  die "curl et unzip sont nécessaires pour télécharger Gradle."
fi
mkdir -p "$CACHE_ROOT"

if [[ ! -x "$GRADLE_HOME_LOCAL/bin/gradle" ]]; then
  say "Téléchargement de Gradle $GRADLE_VERSION depuis la distribution officielle"
  curl -fL --retry 3 "https://services.gradle.org/distributions/gradle-$GRADLE_VERSION-bin.zip" -o "$GRADLE_ZIP"
  curl -fsSL "https://services.gradle.org/distributions/gradle-$GRADLE_VERSION-bin.zip.sha256" -o "$GRADLE_ZIP.sha256"
  EXPECTED="$(tr -d '[:space:]' < "$GRADLE_ZIP.sha256")"
  ACTUAL="$(sha256sum "$GRADLE_ZIP" | awk '{print $1}')"
  [[ "$EXPECTED" == "$ACTUAL" ]] || die "Vérification SHA-256 de Gradle échouée."
  unzip -q "$GRADLE_ZIP" -d "$CACHE_ROOT"
  rm -f "$GRADLE_ZIP" "$GRADLE_ZIP.sha256"
fi

say "Compilation de WebApp Manager"
cd "$PROJECT_DIR"
"$GRADLE_HOME_LOCAL/bin/gradle" --no-daemon --stacktrace assembleDebug

APK="$PROJECT_DIR/app/build/outputs/apk/debug/app-debug.apk"
[[ -f "$APK" ]] || die "La compilation s'est terminée sans produire l'APK attendu."
say "Compilation réussie"
printf 'APK : %s\n' "$APK"
