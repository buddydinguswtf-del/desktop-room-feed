#!/usr/bin/env python3
"""Generate config: fresh token + Tailscale bind auto-detect. Prints phone settings."""
import ipaddress, json, secrets, socket, subprocess, sys
from pathlib import Path
HERE = Path(__file__).resolve().parent
CFG = HERE / "desktop_feed_config.json"

def tailscale_ip():
    for exe in ("tailscale", r"C:\Program Files\Tailscale\tailscale.exe"):
     for args in (["ip","-4"],["ip","--4"],["ip"]):
        try:
            out = subprocess.check_output([exe]+args, text=True, timeout=5, stderr=subprocess.DEVNULL)
            for line in out.splitlines():
                ip = line.strip()
                if ipaddress.ip_address(ip) in ipaddress.ip_network("100.64.0.0/10"):
                    return ip
        except Exception:
            pass
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            ip = info[4][0]
            if ipaddress.ip_address(ip) in ipaddress.ip_network("100.64.0.0/10"):
                return ip
    except Exception:
        pass
    return None

def main():
    cfg = {"bind": "auto", "port": 8898, "token": secrets.token_urlsafe(24),
           "fps": 10, "width": 1280, "jpeg_quality": 70, "remote_enabled": False}
    if CFG.exists() and "--keep-token" in sys.argv:
        try:
            old = json.loads(CFG.read_text())
            if old.get("token") and old["token"] != "CHANGE_ME":
                cfg["token"] = old["token"]
            for k in ("port", "fps", "width", "jpeg_quality", "remote_enabled"):
                if k in old: cfg[k] = old[k]
        except Exception:
            pass
    ip = tailscale_ip()
    cfg["bind"] = ip or "auto"
    CFG.write_text(json.dumps(cfg, indent=2))
    print()
    print("=== Desktop Feed phone settings ===")
    if ip:
        print(f"Server: http://{ip}:{cfg['port']}")
    else:
        print("Server: Tailscale IP NOT FOUND - install/sign in to Tailscale, connect, re-run configure.py")
        print(f"        (server will auto-detect bind at startup; port {cfg['port']})")
    print(f"Token:  {cfg['token']}")
    print("Enter Server + Token in the Desktop Feed phone app, Tailscale ON, tap Start.")
    print(f"Config: {CFG}")

if __name__ == "__main__":
    main()
