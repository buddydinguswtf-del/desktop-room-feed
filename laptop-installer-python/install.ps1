# Desktop Feed server installer (laptop/Windows)
# Usage: powershell -ExecutionPolicy Bypass -File install.ps1 [-Autostart] [-NoStart]
param([switch]$Autostart, [switch]$NoStart)
$ErrorActionPreference = "Stop"
$Src = Join-Path $PSScriptRoot "server"
$Dest = Join-Path $env:USERPROFILE "desktop-feed"
Write-Host "Installing Desktop Feed server to $Dest"
New-Item -ItemType Directory -Force -Path $Dest | Out-Null
Copy-Item (Join-Path $Src "*") $Dest -Recurse -Force

# Find Python
$py = $null
foreach ($c in @("py","python","python3")) {
  $cmd = Get-Command $c -ErrorAction SilentlyContinue
  if ($cmd) { $py = $c; break }
}
if (-not $py) {
  Write-Host "Python not found. Install Python 3 from https://www.python.org/downloads/ (tick 'Add python.exe to PATH'), then re-run install.bat"
  exit 1
}
Write-Host "Using $py"
& $py -m pip install --user --upgrade pip
& $py -m pip install --user -r (Join-Path $Dest "requirements.txt")

# Fresh token + Tailscale auto-detect (keeps existing token on reinstall)
& $py (Join-Path $Dest "configure.py") --keep-token

if ($Autostart) {
  $startup = [Environment]::GetFolderPath("Startup")
  $lnk = Join-Path $startup "DesktopFeed.lnk"
  $ws = New-Object -ComObject WScript.Shell
  $sc = $ws.CreateShortcut($lnk)
  $pyw = (& $py -c "import sys,os;print(sys.executable.replace('python.exe','pythonw.exe'))").Trim()
  $sc.TargetPath = $pyw
  $sc.Arguments = "`"$Dest\desktop_feed_server.py`""
  $sc.WorkingDirectory = $Dest
  $sc.Save()
  Write-Host "Autostart enabled: $lnk"
} else {
  Write-Host "Autostart NOT enabled (re-run with -Autostart to enable)."
}

if (-not $NoStart) {
  $pyw = (& $py -c "import sys;print(sys.executable.replace('python.exe','pythonw.exe'))").Trim()
  Start-Process $pyw -ArgumentList "`"$Dest\desktop_feed_server.py`"" -WorkingDirectory $Dest -WindowStyle Hidden
  Write-Host "Server started hidden. Health: check Server URL above + /health in browser (Tailscale on)."
}
Write-Host "Done. Phone app: desktopfeed-v1.0.apk in this package; enter Server + Token printed above."
Write-Host "Uninstall: uninstall.bat"
