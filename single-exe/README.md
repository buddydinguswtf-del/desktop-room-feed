# Desktop+Room Feed — single exe, embedded Tailscale
No Python. No separate Tailscale install on PC/laptop.
## Run
1. Double-click DesktopFeed.exe (first run creates desktop_feed_config.json with random token, prints it).
2. First enrollment: open login-url.txt URL, sign in to your tailnet, approve device `desktop-feed`.
   Or auth key: `DesktopFeed.exe -authkey tskey-auth-...` / set TS_AUTHKEY. Use reusable+ephemeral? Prefer one-time, tagged, short expiry; never share/commit.
3. Phone: Tailscale Connected, install desktoproomfeed-v2.0.apk, Server `http://desktop-feed:8898`, Token from connection.txt/config, Start. Tabs: Desktop / Room.
## Endpoints (token required)
- /desktop/stream.mjpg /desktop/snapshot.jpg (also legacy /stream.mjpg)
- /room/stream.mjpg /room/snapshot.jpg /room/status — proxied from room_upstream in config (default existing room server http://100.x.x.x:8896; set room_token to its token). Webcam/YOLO still that server; unified entry point is this exe.
- /health /status, POST /remote, POST /input (remote OFF default)
## Config desktop_feed_config.json
hostname, port 8898, token, fps, width, jpeg_quality, remote_enabled, room_upstream, room_token
## Security
- tsnet userspace node: only this app listens on tailnet, no system VPN/routes, no LAN/internet listener (except -local test flag).
- State in tsnet-state/ = node identity, keep private, delete to de-enroll; also remove device in Tailscale admin.
- Token still required (defense in depth); remote input OFF by default.
- Auth key = credential: env/flag only, not in config/zip.
## Notes
- Exe ~21MB (tsnet+gVisor). Unsigned: SmartScreen may warn.
- Not yet run on Windows/laptop; capture/input code cross-compiled, needs first-run test.
- Bundling tailscale.exe alternative rejected: separate daemon/service, admin, larger, system VPN conflicts.
