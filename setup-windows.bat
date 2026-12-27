@echo off
setlocal
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0setup-windows.ps1"
if errorlevel 1 (
  echo.
  echo L'installation des outils a echoue. Lis le message ci-dessus.
  pause
  exit /b 1
)
echo.
echo Outils installes. Lance maintenant build.bat.
pause
