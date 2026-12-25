# Desktop + Room Feed

Live PC desktop and webcam/room feed to one Android app, Tailscale-only, token-authenticated. Remote input OFF by default.

- `app/` combined Android app (Desktop / Room tabs), build with `build.py`
- `single-exe/` Go + embedded Tailscale (tsnet) server, no Python or separate Tailscale install required; first run generates a random token
- `laptop-installer-python/` Python installer alternative
- `server/` Python desktop feed server

Set your own server IP/hostname and token in the app; defaults are placeholders (`100.x.x.x`, `CHANGE_ME`). Never commit real tokens or config files.

## Room motion alerts (v2.1)
Alerts switch + sensitivity (1-100) + cooldown (s) in app; foreground poller checks `/room/events` every 10s and posts Android notifications for motion / person entered / room empty. Settings POST to `/room/settings`.
