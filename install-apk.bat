@echo off
setlocal EnableExtensions
pushd "%~dp0"

set "SDK=%LOCALAPPDATA%\WebAppManagerBuild\android-sdk"
set "ADB=%SDK%\platform-tools\adb.exe"
set "APK=app\build\outputs\apk\debug\app-debug.apk"

if not exist "%ADB%" (
  echo ADB absent. Lance d'abord setup-windows.bat.
  popd
  exit /b 1
)
if not exist "%APK%" (
  echo APK absent. Lance d'abord build.bat.
  popd
  exit /b 1
)

echo Verification du telephone...
"%ADB%" devices
echo.
echo Si le Pixel affiche une demande d'autorisation USB, accepte-la.
pause
"%ADB%" install -r "%APK%"
if errorlevel 1 (
  echo.
  echo Installation echouee. Verifie le cable, le debogage USB et l'autorisation ADB.
  popd
  exit /b 1
)
echo.
echo WebApp Manager est installe sur le telephone.
popd
endlocal
