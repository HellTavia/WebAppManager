$ErrorActionPreference = "Stop"

$root = Join-Path $env:LOCALAPPDATA "WebAppManagerBuild"
$sdkRoot = Join-Path $root "android-sdk"
$jdkRoot = Join-Path $root "jdk-17"
New-Item -ItemType Directory -Force -Path $root | Out-Null

Write-Host "=== Installation des outils de compilation WebApp Manager ===" -ForegroundColor Cyan
Write-Host "Les telechargements peuvent depasser 400 Mo."
Write-Host "Aucun Android Studio ni Git ne sera installe."

# JDK 17 from Eclipse Adoptium's official binary API.
if (-not (Test-Path (Join-Path $jdkRoot "bin\java.exe"))) {
    Write-Host "`n[1/3] Telechargement du JDK 17 (Eclipse Temurin)..."
    $jdkZip = Join-Path $root "temurin-jdk17.zip"
    $jdkUrl = "https://api.adoptium.net/v3/binary/latest/17/ga/windows/x64/jdk/hotspot/normal/eclipse"
    Invoke-WebRequest -Uri $jdkUrl -OutFile $jdkZip
    $extract = Join-Path $root "jdk-extract"
    if (Test-Path $extract) { Remove-Item $extract -Recurse -Force }
    Expand-Archive -Path $jdkZip -DestinationPath $extract -Force
    $javaExe = Get-ChildItem -Path $extract -Filter java.exe -Recurse | Where-Object { $_.Directory.Name -eq "bin" } | Select-Object -First 1
    if (-not $javaExe) { throw "Le JDK telecharge ne contient pas bin\java.exe." }
    $sourceJdk = Split-Path $javaExe.Directory.FullName -Parent
    if (Test-Path $jdkRoot) { Remove-Item $jdkRoot -Recurse -Force }
    Move-Item -Path $sourceJdk -Destination $jdkRoot
    Remove-Item $extract -Recurse -Force
    Remove-Item $jdkZip -Force
} else {
    Write-Host "`n[1/3] JDK 17 deja present."
}

# Android SDK command-line tools from Google's official download page.
$sdkManager = Join-Path $sdkRoot "cmdline-tools\latest\bin\sdkmanager.bat"
if (-not (Test-Path $sdkManager)) {
    Write-Host "`n[2/3] Telechargement des Android SDK Command-line Tools..."
    $toolsZip = Join-Path $root "android-commandlinetools.zip"
    $toolsUrl = "https://dl.google.com/android/repository/commandlinetools-win-15859902_latest.zip"
    Invoke-WebRequest -Uri $toolsUrl -OutFile $toolsZip

    # Verify SHA-256 against the checksum published by Android Developers.
    $expected = "90ae805d20434428bffcb699c290860f19bb5f66a67e6b330067e3de801fb04a"
    $actual = (Get-FileHash -Path $toolsZip -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($actual -ne $expected) {
        Remove-Item $toolsZip -Force
        throw "Verification SHA-256 echouee pour les outils Android. Aucun fichier ne sera installe."
    }

    $extract = Join-Path $root "android-tools-extract"
    if (Test-Path $extract) { Remove-Item $extract -Recurse -Force }
    Expand-Archive -Path $toolsZip -DestinationPath $extract -Force
    $target = Join-Path $sdkRoot "cmdline-tools\latest"
    New-Item -ItemType Directory -Force -Path (Split-Path $target -Parent) | Out-Null
    if (Test-Path $target) { Remove-Item $target -Recurse -Force }
    Move-Item -Path (Join-Path $extract "cmdline-tools") -Destination $target
    Remove-Item $extract -Recurse -Force
    Remove-Item $toolsZip -Force
} else {
    Write-Host "`n[2/3] Android SDK Command-line Tools deja presents."
}

$env:JAVA_HOME = $jdkRoot
$env:ANDROID_SDK_ROOT = $sdkRoot
$env:ANDROID_HOME = $sdkRoot
$env:Path = (Join-Path $jdkRoot "bin") + ";" + (Join-Path $sdkRoot "platform-tools") + ";" + $env:Path

Write-Host "`n[3/3] Acceptation des licences Android et installation du SDK..."
Write-Host "Quand sdkmanager demande une licence, tape y puis Entree."
& $sdkManager "--sdk_root=$sdkRoot" --licenses
if ($LASTEXITCODE -ne 0) { throw "L'acceptation des licences Android a echoue." }

& $sdkManager "--sdk_root=$sdkRoot" "platform-tools" "platforms;android-36" "build-tools;36.0.0"
if ($LASTEXITCODE -ne 0) { throw "L'installation des composants Android a echoue." }

# Persist environment variables for future PowerShell/CMD windows.
[Environment]::SetEnvironmentVariable("JAVA_HOME", $jdkRoot, "User")
[Environment]::SetEnvironmentVariable("ANDROID_SDK_ROOT", $sdkRoot, "User")
[Environment]::SetEnvironmentVariable("ANDROID_HOME", $sdkRoot, "User")

Write-Host "`nInstallation terminee." -ForegroundColor Green
Write-Host "JDK : $jdkRoot"
Write-Host "SDK : $sdkRoot"
Write-Host "Tu peux maintenant lancer build.bat dans le dossier du projet."
