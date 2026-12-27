#!/usr/bin/env bash
set -Eeuo pipefail

# WebApp Manager - Linux build environment bootstrap
# Supports Debian/Ubuntu automatic package installation; other distros can
# use an existing JDK 17 and install the Android SDK command-line tools.

SDK_ROOT="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Android/Sdk}}"
TOOLS_VERSION="15859902"
TOOLS_ZIP="commandlinetools-linux-${TOOLS_VERSION}_latest.zip"
TOOLS_URL="https://dl.google.com/android/repository/${TOOLS_ZIP}"
TOOLS_SHA256="4e4c464f145a7512b57d088ac6c278c03c9eea610886b35a5e0804e74eedf583"
WORK_DIR="$(mktemp -d)"
cleanup() { rm -rf "$WORK_DIR"; }
trap cleanup EXIT

say() { printf '\n\033[1;36m%s\033[0m\n' "$*"; }
die() { printf '\nERREUR: %s\n' "$*" >&2; exit 1; }

say "=== WebApp Manager : préparation Linux ==="
printf 'SDK Android : %s\n' "$SDK_ROOT"

# Gradle 8.13 + Android Gradle Plugin 8.13 peuvent fonctionner avec JDK 17 ou 21.
# Le bytecode Android reste ciblé sur Java 17 dans app/build.gradle.kts.
if ! command -v java >/dev/null 2>&1; then
  if command -v apt-get >/dev/null 2>&1; then
    say "Java absent : tentative d'installation d'un JDK compatible (17 ou 21)"
    if [[ "${EUID}" -eq 0 ]]; then SUDO=; else SUDO="sudo"; fi
    command -v sudo >/dev/null 2>&1 || [[ -z "$SUDO" ]] || die "sudo est requis pour installer les paquets."
    $SUDO apt-get update
    if ! $SUDO apt-get install -y openjdk-17-jdk; then
      say "OpenJDK 17 indisponible dans les dépôts configurés ; essai avec OpenJDK 21."
      $SUDO apt-get install -y openjdk-21-jdk
    fi
    $SUDO apt-get install -y curl unzip ca-certificates
  else
    die "Java absent. Installe un JDK 17 ou 21, ainsi que curl/unzip. Sur MX/Debian : sudo apt install openjdk-17-jdk ou openjdk-21-jdk."
  fi
fi

JAVA_BIN="$(command -v java)"
JAVA_REAL="$(readlink -f "$JAVA_BIN")"
JAVA_HOME_DETECTED="$(dirname "$(dirname "$JAVA_REAL")")"
export JAVA_HOME="${JAVA_HOME:-$JAVA_HOME_DETECTED}"
export PATH="$JAVA_HOME/bin:$PATH"
[[ -x "$JAVA_HOME/bin/javac" ]] || die "Un JDK complet est requis (javac introuvable dans $JAVA_HOME/bin)."
JAVA_MAJOR="$("$JAVA_HOME/bin/java" -version 2>&1 | awk -F '"' '/version/ {split($2,v,"."); if (v[1]=="1") print v[2]; else print v[1]; exit}')"
[[ "$JAVA_MAJOR" == "17" || "$JAVA_MAJOR" == "21" ]] || die "JDK 17 ou 21 requis. Version détectée : ${JAVA_MAJOR:-inconnue}. JAVA_HOME=$JAVA_HOME"
say "JDK compatible détecté : Java $JAVA_MAJOR ($JAVA_HOME)"

command -v curl >/dev/null 2>&1 || die "curl est requis."
command -v unzip >/dev/null 2>&1 || die "unzip est requis."
mkdir -p "$SDK_ROOT/cmdline-tools"

SDKMANAGER="$SDK_ROOT/cmdline-tools/latest/bin/sdkmanager"
if [[ ! -x "$SDKMANAGER" ]]; then
  say "Téléchargement des Android SDK Command-line Tools officiels"
  curl -fL --retry 3 "$TOOLS_URL" -o "$WORK_DIR/$TOOLS_ZIP"
  printf '%s  %s\n' "$TOOLS_SHA256" "$WORK_DIR/$TOOLS_ZIP" | sha256sum -c - || die "La vérification SHA-256 des outils Android a échoué."
  mkdir -p "$WORK_DIR/extract"
  unzip -q "$WORK_DIR/$TOOLS_ZIP" -d "$WORK_DIR/extract"
  [[ -d "$WORK_DIR/extract/cmdline-tools" ]] || die "Archive Android inattendue."
  rm -rf "$SDK_ROOT/cmdline-tools/latest"
  mv "$WORK_DIR/extract/cmdline-tools" "$SDK_ROOT/cmdline-tools/latest"
else
  say "Android SDK Command-line Tools déjà présents."
fi

export ANDROID_SDK_ROOT="$SDK_ROOT"
export ANDROID_HOME="$SDK_ROOT"
SDKMANAGER="$SDK_ROOT/cmdline-tools/latest/bin/sdkmanager"

say "Acceptation interactive des licences Android"
printf 'Lis les licences et réponds y lorsque tu souhaites les accepter.\n'
"$SDKMANAGER" --sdk_root="$SDK_ROOT" --licenses

say "Installation des composants Android nécessaires"
"$SDKMANAGER" --sdk_root="$SDK_ROOT" \
  "platform-tools" "platforms;android-36" "build-tools;36.0.0"

cat <<EOF2

Préparation terminée.
JDK : $JAVA_HOME
Android SDK : $ANDROID_SDK_ROOT

Pour compiler : ./build-linux.sh
Pour installer sur un téléphone USB : ./install-apk-linux.sh

Ces variables sont définies pour cette session uniquement. Si nécessaire,
ajoute les lignes suivantes à ~/.bashrc ou ~/.zshrc :
  export JAVA_HOME="$JAVA_HOME"
  export ANDROID_SDK_ROOT="$ANDROID_SDK_ROOT"
  export ANDROID_HOME="$ANDROID_SDK_ROOT"
  export PATH="\$JAVA_HOME/bin:\$ANDROID_SDK_ROOT/platform-tools:\$PATH"
EOF2
