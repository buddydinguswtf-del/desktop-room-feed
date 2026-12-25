#!/usr/bin/env python3
"""Live desktop feed PC -> phone, Tailscale-only.
Binds only PC tailnet IP, rejects non-tailnet clients, token required.
Endpoints: /health /status /snapshot.jpg /stream.mjpg (?token= or X-Token)
Remote input: POST /remote {enabled:bool} session toggle (OFF by default,
config remote_enabled), POST /input {type:move|click|scroll|key|text,...}
only accepted while remote is enabled. Coordinates normalized 0..1.
Config: desktop_feed_config.json {bind,port,token,fps,width,jpeg_quality,
remote_enabled}. Run hidden: pythonw desktop_feed_server.py
"""
import json, os, threading, time, hmac, ipaddress, io, ctypes, urllib.request, urllib.error
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlparse, parse_qs
from datetime import datetime

HERE = Path(__file__).resolve().parent
CFG_FILE = HERE / "desktop_feed_config.json"
DEFAULTS = {"bind": "100.x.x.x", "port": 8898, "token": "CHANGE_ME",
            "fps": 10, "width": 1280, "jpeg_quality": 70,
            "remote_enabled": False,
            "room_upstream": "http://100.x.x.x:8896", "room_token": "",
            "audio_enabled": True, "audio_device": ""}
cfg = dict(DEFAULTS)
if CFG_FILE.exists():
    try: cfg.update(json.loads(CFG_FILE.read_text()))
    except Exception: pass

state = {"jpeg": None, "time": None, "error": "starting", "frames": 0,
         "screen": None, "remote_enabled": bool(cfg["remote_enabled"])}
lock = threading.Lock()
try:
    from audio_feed import AudioHub, start_capture
    audio_hub = AudioHub("desktop")
    if cfg.get("audio_enabled", True):
        start_capture(audio_hub, "desktop", cfg.get("audio_device",""))
except Exception as _e:
    audio_hub = None
user32 = ctypes.windll.user32 if os.name == "nt" else None

def screen_size():
    return user32.GetSystemMetrics(0), user32.GetSystemMetrics(1)

def capture_loop():
    try:
        import cv2, numpy as np
    except Exception as e:
        with lock: state["error"] = f"import cv2/numpy: {e}"
        return
    gdi32 = ctypes.windll.gdi32
    while True:
        try:
            t0 = time.time()
            sw, sh = screen_size()
            hdc = user32.GetDC(0)
            mem = gdi32.CreateCompatibleDC(hdc)
            bmp = gdi32.CreateCompatibleBitmap(hdc, sw, sh)
            gdi32.SelectObject(mem, bmp)
            gdi32.BitBlt(mem, 0, 0, sw, sh, hdc, 0, 0, 0x00CC0020)  # SRCCOPY
            class BMI(ctypes.Structure):
                _fields_ = [("biSize", ctypes.c_uint32), ("biWidth", ctypes.c_long),
                            ("biHeight", ctypes.c_long), ("biPlanes", ctypes.c_ushort),
                            ("biBitCount", ctypes.c_ushort), ("biCompression", ctypes.c_uint32),
                            ("biSizeImage", ctypes.c_uint32), ("biXPels", ctypes.c_long),
                            ("biYPels", ctypes.c_long), ("biClrUsed", ctypes.c_uint32),
                            ("biClrImportant", ctypes.c_uint32)]
            bmi = BMI(); bmi.biSize = ctypes.sizeof(BMI); bmi.biWidth = sw
            bmi.biHeight = -sh; bmi.biPlanes = 1; bmi.biBitCount = 32
            buf = ctypes.create_string_buffer(sw * sh * 4)
            gdi32.GetDIBits(mem, bmp, 0, sh, buf, ctypes.byref(bmi), 0)
            gdi32.DeleteObject(bmp); gdi32.DeleteDC(mem); user32.ReleaseDC(0, hdc)
            frame = np.frombuffer(buf, dtype=np.uint8).reshape(sh, sw, 4)[:, :, :3].copy()
            tw = int(cfg["width"])
            if sw > tw:
                frame = cv2.resize(frame, (tw, int(sh * tw / sw)))
            try:
                class PT(ctypes.Structure):
                    _fields_ = [("x", ctypes.c_long), ("y", ctypes.c_long)]
                pt = PT(); user32.GetCursorPos(ctypes.byref(pt))
                cx, cy = int(pt.x * frame.shape[1] / sw), int(pt.y * frame.shape[0] / sh)
                cv2.circle(frame, (cx, cy), 8, (60, 60, 255), 3)
                cv2.line(frame, (cx, cy), (cx + 16, cy + 20), (60, 60, 255), 3)
            except Exception:
                pass
            ok, enc = cv2.imencode(".jpg", frame,
                                   [cv2.IMWRITE_JPEG_QUALITY, int(cfg["jpeg_quality"])])
            if ok:
                with lock:
                    state["jpeg"] = enc.tobytes(); state["error"] = None
                    state["screen"] = [sw, sh]; state["frames"] += 1
                    state["time"] = datetime.now().isoformat(timespec="seconds")
            time.sleep(max(0.0, 1.0 / max(1, cfg["fps"]) - (time.time() - t0)))
        except Exception as e:
            with lock: state["error"] = f"capture: {e}"
            time.sleep(2)

# ---- remote input (only while enabled) ----
VK = {"enter": 0x0D, "tab": 0x09, "esc": 0x1B, "space": 0x20,
      "backspace": 0x08, "delete": 0x2E, "home": 0x24, "end": 0x23,
      "pageup": 0x21, "pagedown": 0x22, "up": 0x26, "down": 0x28,
      "left": 0x25, "right": 0x27, "ctrl": 0x11, "alt": 0x12,
      "shift": 0x10, "win": 0x5B}

def do_input(d):
    sw, sh = screen_size()
    t = d.get("type")
    x = int(float(d.get("x", 0)) * sw); y = int(float(d.get("y", 0)) * sh)
    if t == "move":
        user32.SetCursorPos(x, y)
    elif t == "click":
        user32.SetCursorPos(x, y)
        down, up = {"left": (0x0002, 0x0004), "right": (0x0008, 0x0010),
                    "middle": (0x0020, 0x0040)}[d.get("button", "left")]
        for _ in range(2 if d.get("double") else 1):
            user32.mouse_event(down, 0, 0, 0, 0)
            user32.mouse_event(up, 0, 0, 0, 0)
    elif t == "scroll":
        user32.mouse_event(0x0800, 0, 0, int(d.get("amount", 3)) * 120, 0)
    elif t == "key":
        vk = VK[d["key"].lower()]
        user32.keybd_event(vk, 0, 0, 0); user32.keybd_event(vk, 0, 2, 0)
    elif t == "text":
        for ch in str(d.get("text", ""))[:500]:
            if ch == "\n":
                user32.keybd_event(0x0D, 0, 0, 0); user32.keybd_event(0x0D, 0, 2, 0)
            else:
                user32.keybd_event(0, ord(ch), 0x0004, 0)          # UNICODE down
                user32.keybd_event(0, ord(ch), 0x0004 | 0x0002, 0)  # up
    else:
        raise ValueError(f"unknown input type {t}")
    return t

def tailnet_ok(ip):
    try: return ipaddress.ip_address(ip) in ipaddress.ip_network("100.64.0.0/10")
    except Exception: return False

class H(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def authed(self, q):
        tok = q.get("token", [""])[0] or self.headers.get("X-Token", "")
        return cfg["token"] != "CHANGE_ME" and hmac.compare_digest(tok, cfg["token"])
    def send_json(self, code, obj):
        b = json.dumps(obj).encode()
        self.send_response(code); self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(b))); self.end_headers()
        self.wfile.write(b)

    def proxy_room(self, path, query, method="GET", body=None):
        base = str(cfg.get("room_upstream", "")).rstrip("/")
        if not base:
            return self.send_json(503, {"error": "room upstream not configured"})
        q = dict(query); q["token"] = [cfg.get("room_token", "")]
        from urllib.parse import urlencode
        url = base + path + "?" + urlencode({k: v[0] for k, v in q.items()})
        req = urllib.request.Request(url, data=body, method=method,
              headers={"Content-Type": "application/json"})
        try:
            resp = urllib.request.urlopen(req, timeout=20)
        except urllib.error.HTTPError as e:
            resp = e
        except Exception as e:
            return self.send_json(502, {"error": f"room upstream: {e}"})
        self.send_response(resp.status)
        for k, v in resp.headers.items():
            if k.lower() not in ("content-length", "transfer-encoding", "connection"):
                self.send_header(k, v)
        self.send_header("Cache-Control", "no-cache"); self.end_headers()
        try:
            while True:
                chunk = resp.read(65536)
                if not chunk: break
                self.wfile.write(chunk); self.wfile.flush()
        except (BrokenPipeError, ConnectionResetError):
            pass
    def proxy_room_ws(self, path):
        """Raw-relay a WebSocket to room upstream, injecting room token."""
        import socket as _s
        from urllib.parse import urlparse as _up, quote as _q
        base = _up(str(cfg.get("room_upstream", "")))
        if not base.hostname:
            return self.send_json(503, {"error": "room upstream not configured"})
        try:
            up = _s.create_connection((base.hostname, base.port or 80), timeout=10)
        except Exception as e:
            return self.send_json(502, {"error": f"room upstream: {e}"})
        req = (f"GET {path}?token={_q(cfg.get('room_token',''))} HTTP/1.1\r\n"
               f"Host: {base.hostname}:{base.port or 80}\r\n"
               "Upgrade: websocket\r\nConnection: Upgrade\r\n"
               f"Sec-WebSocket-Key: {self.headers.get('Sec-WebSocket-Key','')}\r\n"
               "Sec-WebSocket-Version: 13\r\n\r\n")
        up.sendall(req.encode())
        # relay upstream handshake response verbatim
        buf = b""
        while b"\r\n\r\n" not in buf:
            chunk = up.recv(4096)
            if not chunk: break
            buf += chunk
        head, _, rest = buf.partition(b"\r\n\r\n")
        if b" 101 " not in head.split(b"\r\n")[0]:
            up.close()
            return self.send_json(502, {"error": "room audio handshake failed"})
        self.wfile.write(head + b"\r\n\r\n" + rest); self.wfile.flush()
        self.connection.setblocking(False); up.setblocking(False)
        import select as _sel
        try:
            while True:
                r, _, _ = _sel.select([self.connection, up], [], [], 30)
                if not r: break
                for src in r:
                    data = src.recv(65536)
                    if not data: raise ConnectionResetError
                    (up if src is self.connection else self.connection).sendall(data)
        except (BrokenPipeError, ConnectionResetError, OSError):
            pass
        finally:
            up.close()
    def do_POST(self):
        if not tailnet_ok(self.client_address[0]):
            return self.send_json(403, {"error": "tailnet only"})
        u = urlparse(self.path); q = parse_qs(u.query)
        if not self.authed(q):
            return self.send_json(401, {"error": "bad token"})
        try:
            n = int(self.headers.get("Content-Length", 0))
            d = json.loads(self.rfile.read(n) or b"{}")
        except Exception:
            return self.send_json(400, {"error": "bad json"})
        if u.path == "/room/settings":
            return self.proxy_room("/settings", q, "POST", json.dumps(d).encode())
        if u.path in ("/audio/settings", "/desktop/audio/settings"):
            if audio_hub is None: return self.send_json(503, {"error": "audio unavailable"})
            return self.send_json(200, {"ok": True, "audio": audio_hub.set(d.get("muted"), d.get("volume"))})
        if u.path == "/room/audio/settings":
            return self.proxy_room("/audio/settings", q, "POST", json.dumps(d).encode())
        if u.path == "/remote":
            with lock: state["remote_enabled"] = bool(d.get("enabled"))
            return self.send_json(200, {"remote_enabled": state["remote_enabled"]})
        if u.path == "/input":
            with lock: enabled = state["remote_enabled"]
            if not enabled:
                return self.send_json(403, {"error": "remote disabled (toggle in app)"})
            try:
                return self.send_json(200, {"ok": True, "did": do_input(d)})
            except Exception as e:
                return self.send_json(400, {"error": str(e)})
        self.send_json(404, {"error": "not found"})
    def do_GET(self):
        if not tailnet_ok(self.client_address[0]):
            return self.send_json(403, {"error": "tailnet only"})
        u = urlparse(self.path); q = parse_qs(u.query)
        if u.path == "/health":
            with lock: return self.send_json(200, {"ok": True, "error": state["error"],
                "frames": state["frames"], "time": state["time"]})
        if not self.authed(q):
            return self.send_json(401, {"error": "bad token"})
        if u.path in ("/audio.ws", "/desktop/audio.ws"):
            if audio_hub is None: return self.send_json(503, {"error": "audio unavailable"})
            return audio_hub.serve_ws(self)
        if u.path == "/room/audio.ws":
            return self.proxy_room_ws("/audio.ws")
        if u.path.startswith("/room/"):
            return self.proxy_room(u.path[5:], q)
        if u.path in ("/desktop/status",):
            u_path = "/status"
        else:
            u_path = u.path
        if u_path == "/status":
            with lock: out = {k: state[k] for k in
                ("time", "error", "frames", "screen", "remote_enabled")}
            out["audio"] = audio_hub.status() if audio_hub else None
            return self.send_json(200, out)
        if u_path in ("/snapshot.jpg", "/desktop/snapshot.jpg"):
            with lock: jpg = state["jpeg"]
            if not jpg: return self.send_json(503, {"error": state["error"] or "no frame"})
            self.send_response(200); self.send_header("Content-Type", "image/jpeg")
            self.send_header("Content-Length", str(len(jpg))); self.end_headers()
            self.wfile.write(jpg); return
        if u_path in ("/stream.mjpg", "/desktop/stream.mjpg"):
            self.send_response(200)
            self.send_header("Content-Type", "multipart/x-mixed-replace; boundary=frame")
            self.send_header("Cache-Control", "no-cache"); self.end_headers()
            last = -1
            try:
                while True:
                    with lock: jpg, frames = state["jpeg"], state["frames"]
                    if jpg and frames != last:
                        last = frames
                        self.wfile.write(b"--frame\r\nContent-Type: image/jpeg\r\n"
                            b"Content-Length: " + str(len(jpg)).encode() + b"\r\n\r\n" + jpg + b"\r\n")
                        self.wfile.flush()
                    time.sleep(1.0 / max(1, cfg["fps"]))
            except (BrokenPipeError, ConnectionResetError):
                pass
            return
        self.send_json(404, {"error": "not found"})

if __name__ == "__main__":
    threading.Thread(target=capture_loop, daemon=True).start()
    srv = ThreadingHTTPServer((cfg["bind"], cfg["port"]), H)
    print(f"desktop feed http://{cfg['bind']}:{cfg['port']}/stream.mjpg", flush=True)
    srv.serve_forever()
