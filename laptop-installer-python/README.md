# Desktop Feed — Laptop Installer

Live laptop desktop to phone, **Tailscale-only**, token required. Remote input OFF by default.

## Requirements (laptop)
- Windows 10/11
- Python 3 (https://www.python.org/downloads/ — tick “Add python.exe to PATH”)
- Tailscale installed, signed in, **Connected** (same tailnet as phone)
- Phone: Tailscale Connected + Desktop Feed app (`desktopfeed-v1.0.apk` included)

## Install
1. Unzip this package on the laptop.
2. Double-click **`install.bat`** → choose 1 (install+start) or 2 (+ autostart on login).
   - Copies server to `%USERPROFILE%\desktop-feed\`
   - Installs `opencv-python` + `numpy` (pip --user)
   - Generates a **fresh token** and auto-detects the laptop Tailscale IP (100.x)
   - Starts server hidden (`pythonw`)
3. Note the printed **Server** (`http://100.x.x.x:8898`) and **Token**.
4. Phone app: enter Server + Token (fields are editable), Tailscale ON, tap **Start**.
   - Remote switch OFF by default; turn on in app for tap-to-click / type-to-PC.

PowerShell alternative:
```powershell
powershell -ExecutionPolicy Bypass -File install.ps1 -Autostart
```

## Config
`%USERPROFILE%\desktop-feed\desktop_feed_config.json`
- `bind`: `"auto"` = detect Tailscale IP at startup, or set a 100.x IP
- `port`: 8898, `fps`: 10, `width`: 1280, `jpeg_quality`: 70
- `remote_enabled`: false (session toggle in app overrides)
- Regenerate token / re-detect IP: `py %USERPROFILE%\desktop-feed\configure.py`
  (omit `--keep-token` for a new token; update phone app after)

## Start / stop
- Start: double-click `%USERPROFILE%\desktop-feed\start_desktop_feed.pyw`
- Health check (Tailscale on): open `http://<100.x>:8898/health`
- Stop: Task Manager → end the `pythonw` running `desktop_feed_server.py`

## Autostart
Install option 2, or re-run `install.ps1 -Autostart`. Shortcut: Startup folder `DesktopFeed.lnk`.

## Uninstall
Double-click **`uninstall.bat`** (removes autostart + `%USERPROFILE%\desktop-feed\`).

## Security
- Binds only the Tailscale IP, rejects non-tailnet clients, token required on all feed/input endpoints.
- No port forwarding / Funnel needed. Do not share the token.
- Screen capture excludes the real cursor; app shows a red cursor marker.
