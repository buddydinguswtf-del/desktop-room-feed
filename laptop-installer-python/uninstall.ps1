# Desktop Feed uninstaller - removes autostart + install folder. Does not kill other programs.
$Dest = Join-Path $env:USERPROFILE "desktop-feed"
$lnk = Join-Path ([Environment]::GetFolderPath("Startup")) "DesktopFeed.lnk"
if (Test-Path $lnk) { Remove-Item $lnk -Force; Write-Host "Removed autostart shortcut." }
Write-Host "Stop the server first if running (Task Manager: pythonw running desktop_feed_server.py), then press Enter."
Read-Host
if (Test-Path $Dest) { Remove-Item $Dest -Recurse -Force; Write-Host "Removed $Dest" }
Write-Host "Uninstalled. Python packages (opencv-python, numpy) left installed; remove with: py -m pip uninstall opencv-python numpy"
