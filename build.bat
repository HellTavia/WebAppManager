@echo off
setlocal EnableExtensions
pushd "%~dp0"

rem Use the local toolchain installed by setup-windows.ps1 when env vars are absent.
if "%JAVA_HOME%"=="" if exist "%LOCALAPPDATA%\WebAppManagerBuild\jdk-17\bin\java.exe" set "JAVA_HOME=%LOCALAPPDATA%\WebAppManagerBuild\jdk-17"
if "%ANDROID_SDK_ROOT%"=="" if exist "%LOCALAPPDATA%\WebAppManagerBuild\android-sdk\cmdline-tools\latest\bin\sdkmanager.bat" set "ANDROID_SDK_ROOT=%LOCALAPPDATA%\WebAppManagerBuild\android-sdk"

if "%JAVA_HOME%"=="" (
  echo ERREUR: JDK 17 absent. Lance d'abord setup-windows.bat.
  exit /b 1
)
if not exist "%JAVA_HOME%\bin\java.exe" (
  echo ERREUR: JAVA_HOME ne pointe pas vers un JDK valide: %JAVA_HOME%
  exit /b 1
)
if "%ANDROID_SDK_ROOT%"=="" (
  echo ERREUR: Android SDK absent. Lance d'abord setup-windows.bat.
  exit /b 1
)
if not exist "%ANDROID_SDK_ROOT%\platforms\android-36\android.jar" (
  echo ERREUR: Android SDK Platform 36 manquant. Lance setup-windows.bat.
  exit /b 1
)

set "GRADLE_HOME_LOCAL=%USERPROFILE%\.webappmanager\gradle-8.13"
set "GRADLE_EXE=%GRADLE_HOME_LOCAL%\bin\gradle.bat"
if not exist "%GRADLE_EXE%" (
  echo Telechargement de Gradle 8.13...
  powershell -NoProfile -ExecutionPolicy Bypass -Command "$ErrorActionPreference='Stop'; $base=Join-Path $env:USERPROFILE '.webappmanager'; New-Item -ItemType Directory -Force -Path $base ^| Out-Null; $zip=Join-Path $base 'gradle-8.13-bin.zip'; Invoke-WebRequest 'https://services.gradle.org/distributions/gradle-8.13-bin.zip' -OutFile $zip; Expand-Archive -Force $zip $base; Remove-Item $zip"
  if errorlevel 1 (
    echo ERREUR: telechargement de Gradle impossible.
    exit /b 1
  )
)

echo.
echo Java utilise :
"%JAVA_HOME%\bin\java.exe" -version
echo.
echo Compilation de WebApp Manager...
call "%GRADLE_EXE%" --no-daemon --stacktrace assembleDebug
if errorlevel 1 (
  echo.
  echo ECHEC : copie le message d'erreur complet pour diagnostic.
  exit /b 1
)

echo.
echo SUCCES : app\build\outputs\apk\debug\app-debug.apk
popd
endlocal
