# Desktop Feed
Live PC desktop to phone, Tailscale-only.
- Server: C:\Users\<user>\desktop-feed\desktop_feed_server.py, binds 100.x.x.x:8898 only, rejects non-tailnet, token auth (prefilled in app, in desktop_feed_config.json).
- Config desktop_feed_config.json: fps (10), width (1280, scaled), jpeg_quality (70), remote_enabled (false).
- Endpoints: /health /status /snapshot.jpg /stream.mjpg; POST /remote session toggle, POST /input move/click/scroll/key/text (only while remote enabled).
- App: com.buddy.desktopfeed landscape, Start/Stop, Snapshot to Pictures/DesktopFeed, Remote switch OFF by default — turn on to tap-to-click, right-click mode, type-to-PC, Enter/Esc/Bksp.
- Phone: Tailscale Connected, install desktopfeed-v1.0.apk, open Desktop Feed, Start.
- Restart server: open C:\Users\<user>\desktop-feed\start_desktop_feed.pyw (hidden). Cursor shown as red marker.

## Motion, notifications & sound
- Room motion/person events with phone notifications (PollService, sensitivity/cooldown).
- Sound toggle with mute/volume: desktop system audio and room mic via `/desktop/audio.ws` / `/room/audio.ws` (PCM over WebSocket, token + tailnet only). Optional `sounddevice`/`pyaudio` on PC; silence if no backend.
