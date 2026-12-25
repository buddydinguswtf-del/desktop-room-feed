@echo off
setlocal
cd /d %~dp0
echo Desktop Feed installer
echo [1] Install + start now
echo [2] Install + start + autostart on login
set /p CHOICE=Choose 1 or 2:
if "%CHOICE%"=="2" (
  powershell -ExecutionPolicy Bypass -File "%~dp0install.ps1" -Autostart
) else (
  powershell -ExecutionPolicy Bypass -File "%~dp0install.ps1"
)
pause
