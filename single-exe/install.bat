@echo off
mkdir "%USERPROFILE%\DesktopFeed" 2>nul
copy /Y DesktopFeed.exe "%USERPROFILE%\DesktopFeed\"
copy /Y desktoproomfeed-v2.0.apk "%USERPROFILE%\DesktopFeed\"
echo Installed to %USERPROFILE%\DesktopFeed - run DesktopFeed.exe, then open login-url.txt if created.
start "" "%USERPROFILE%\DesktopFeed\DesktopFeed.exe"
pause
