// Desktop Feed: single-exe live desktop -> phone over embedded Tailscale (tsnet).
// No Python, no separate Tailscale install. Windows only for capture/input.
package main

import (
	"bytes"
	"context"
	"crypto/rand"
	"crypto/subtle"
	"encoding/hex"
	"encoding/json"
	"flag"
	"fmt"
	"image"
	"image/color"
	"image/jpeg"
	"io"
	"log"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"regexp"
	"runtime"
	"strings"
	"sync"
	"syscall"
	"tailscale.com/tsnet"
	"time"
	"unsafe"
)

type Config struct {
	Hostname     string `json:"hostname"`
	Port         int    `json:"port"`
	Token        string `json:"token"`
	FPS          int    `json:"fps"`
	Width        int    `json:"width"`
	Quality      int    `json:"jpeg_quality"`
	Remote       bool   `json:"remote_enabled"`
	RoomUpstream string `json:"room_upstream"`
	RoomToken    string `json:"room_token"`
}

var cfg Config
var mu sync.Mutex
var latest []byte
var frames int64
var lastErr string
var screenW, screenH int
var remoteOn bool
var authRe = regexp.MustCompile(`https://login\.tailscale\.com/[^\s"']+`)

func main() {
	local := flag.Bool("local", false, "listen 127.0.0.1 instead of tsnet (test)")
	authKey := flag.String("authkey", os.Getenv("TS_AUTHKEY"), "Tailscale auth key (or TS_AUTHKEY env)")
	hostname := flag.String("hostname", "", "tailnet hostname")
	flag.Parse()
	dir, _ := os.Executable()
	base := filepath.Dir(dir)
	if runtime.GOOS != "windows" && !*local {
		log.Println("warning: capture is Windows-only")
	}
	cfg = Config{Hostname: "desktop-feed", Port: 8898, FPS: 10, Width: 1280, Quality: 70, RoomUpstream: "http://100.x.x.x:8896"}
	cfgPath := filepath.Join(base, "desktop_feed_config.json")
	if b, err := os.ReadFile(cfgPath); err == nil {
		json.Unmarshal(b, &cfg)
	}
	if *hostname != "" {
		cfg.Hostname = *hostname
	}
	if cfg.Token == "" || cfg.Token == "CHANGE_ME" {
		b := make([]byte, 16)
		rand.Read(b)
		cfg.Token = hex.EncodeToString(b)
		out, _ := json.MarshalIndent(cfg, "", "  ")
		os.WriteFile(cfgPath, out, 0600)
	}
	remoteOn = cfg.Remote
	go captureLoop()
	mux := http.NewServeMux()
	mux.HandleFunc("/health", auth(func(w http.ResponseWriter, r *http.Request) {
		json.NewEncoder(w).Encode(map[string]any{"ok": true, "embedded_tailscale": !*local})
	}))
	mux.HandleFunc("/status", auth(func(w http.ResponseWriter, r *http.Request) {
		mu.Lock()
		defer mu.Unlock()
		json.NewEncoder(w).Encode(map[string]any{"ok": latest != nil, "frames": frames, "error": lastErr, "screen": []int{screenW, screenH}, "remote_enabled": remoteOn, "hostname": cfg.Hostname})
	}))
	mux.HandleFunc("/snapshot.jpg", auth(func(w http.ResponseWriter, r *http.Request) {
		mu.Lock()
		b := latest
		mu.Unlock()
		if b == nil {
			http.Error(w, "no frame", 503)
			return
		}
		w.Header().Set("Content-Type", "image/jpeg")
		w.Write(b)
	}))
	mux.HandleFunc("/stream.mjpg", auth(stream))
	mux.HandleFunc("/remote", auth(func(w http.ResponseWriter, r *http.Request) {
		var v struct {
			Enabled bool `json:"enabled"`
		}
		json.NewDecoder(r.Body).Decode(&v)
		mu.Lock()
		remoteOn = v.Enabled
		mu.Unlock()
		json.NewEncoder(w).Encode(map[string]bool{"remote_enabled": v.Enabled})
	}))
	mux.HandleFunc("/input", auth(input))
	mux.HandleFunc("/desktop/stream.mjpg", auth(stream))
	mux.HandleFunc("/desktop/snapshot.jpg", auth(func(w http.ResponseWriter, r *http.Request) { r.URL.Path = "/snapshot.jpg"; mux.ServeHTTP(w, r) }))
	mux.HandleFunc("/room/stream.mjpg", auth(func(w http.ResponseWriter, r *http.Request) { proxyRoom(w, r, "/stream.mjpg") }))
	mux.HandleFunc("/room/snapshot.jpg", auth(func(w http.ResponseWriter, r *http.Request) { proxyRoom(w, r, "/snapshot.jpg") }))
	mux.HandleFunc("/room/status", auth(func(w http.ResponseWriter, r *http.Request) { proxyRoom(w, r, "/status") }))
	mux.HandleFunc("/room/events", auth(func(w http.ResponseWriter, r *http.Request) { proxyRoom(w, r, "/events") }))
	mux.HandleFunc("/room/settings", auth(func(w http.ResponseWriter, r *http.Request) { proxyRoom(w, r, "/settings") }))
	var ln net.Listener
	var err error
	if *local {
		ln, err = net.Listen("tcp", fmt.Sprintf("127.0.0.1:%d", cfg.Port))
		if err != nil {
			log.Fatal(err)
		}
		log.Printf("LOCAL http://127.0.0.1:%d token=%s", cfg.Port, cfg.Token)
	} else {
		s := &tsnet.Server{Dir: filepath.Join(base, "tsnet-state"), Hostname: cfg.Hostname, AuthKey: strings.TrimSpace(*authKey),
			UserLogf: func(f string, a ...any) {
				m := fmt.Sprintf(f, a...)
				log.Print(m)
				if u := authRe.FindString(m); u != "" {
					os.WriteFile(filepath.Join(base, "login-url.txt"), []byte(u+"\n"), 0600)
					log.Printf("LOGIN URL: %s", u)
				}
			},
			Logf: func(string, ...any) {}}
		go loginLoop(s, *authKey != "", base)
		ln, err = s.Listen("tcp", fmt.Sprintf(":%d", cfg.Port))
		if err != nil {
			log.Fatal(err)
		}
		ips, _ := s.TailscaleIPs()
		log.Printf("TAILNET %s ips=%v port=%d token=%s", cfg.Hostname, ips, cfg.Port, cfg.Token)
		os.WriteFile(filepath.Join(base, "connection.txt"), []byte(fmt.Sprintf("Server: http://%s:%d\nToken: %s\n", cfg.Hostname, cfg.Port, cfg.Token)), 0600)
	}
	log.Fatal(http.Serve(ln, mux))
}
func loginLoop(s *tsnet.Server, hasKey bool, base string) {
	for i := 0; i < 180; i++ {
		lc, err := s.LocalClient()
		if err == nil {
			ctx, c := context.WithTimeout(context.Background(), 3*time.Second)
			st, err := lc.Status(ctx)
			c()
			if err == nil && st != nil {
				if st.AuthURL != "" {
					os.WriteFile(filepath.Join(base, "login-url.txt"), []byte(st.AuthURL+"\n"), 0600)
					log.Printf("LOGIN URL: %s", st.AuthURL)
				}
				if st.BackendState == "Running" {
					return
				}
				if !hasKey && st.BackendState == "NeedsLogin" && i%8 == 0 {
					ctx2, c2 := context.WithTimeout(context.Background(), 5*time.Second)
					lc.StartLoginInteractive(ctx2)
					c2()
				}
			}
		}
		time.Sleep(2 * time.Second)
	}
}
func auth(h http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		t := r.Header.Get("X-Token")
		if t == "" {
			t = r.URL.Query().Get("token")
		}
		if subtle.ConstantTimeCompare([]byte(t), []byte(cfg.Token)) != 1 {
			http.Error(w, "unauthorized", 401)
			return
		}
		h(w, r)
	}
}
func stream(w http.ResponseWriter, r *http.Request) {
	fl, ok := w.(http.Flusher)
	if !ok {
		http.Error(w, "no flush", 500)
		return
	}
	w.Header().Set("Content-Type", "multipart/x-mixed-replace; boundary=frame")
	var last int64
	for {
		select {
		case <-r.Context().Done():
			return
		default:
		}
		mu.Lock()
		b := latest
		n := frames
		mu.Unlock()
		if b != nil && n != last {
			last = n
			fmt.Fprintf(w, "--frame\r\nContent-Type: image/jpeg\r\nContent-Length: %d\r\n\r\n", len(b))
			w.Write(b)
			w.Write([]byte("\r\n"))
			fl.Flush()
		}
		time.Sleep(20 * time.Millisecond)
	}
}

// Windows capture/input
var user32 = syscall.NewLazyDLL("user32.dll")
var gdi32 = syscall.NewLazyDLL("gdi32.dll")

func captureLoop() {
	if runtime.GOOS != "windows" {
		mu.Lock()
		lastErr = "capture Windows only"
		mu.Unlock()
		return
	}
	getDC := user32.NewProc("GetDC")
	relDC := user32.NewProc("ReleaseDC")
	metrics := user32.NewProc("GetSystemMetrics")
	cursor := user32.NewProc("GetCursorPos")
	createDC := gdi32.NewProc("CreateCompatibleDC")
	createBmp := gdi32.NewProc("CreateCompatibleBitmap")
	sel := gdi32.NewProc("SelectObject")
	bitblt := gdi32.NewProc("BitBlt")
	dibits := gdi32.NewProc("GetDIBits")
	delObj := gdi32.NewProc("DeleteObject")
	delDC := gdi32.NewProc("DeleteDC")
	type bmi struct {
		Size                   uint32
		W, H                   int32
		Planes, BitCount       uint16
		Compression, SizeImage uint32
		X, Y                   int32
		ClrUsed, ClrImportant  uint32
	}
	interval := time.Second / time.Duration(max(1, cfg.FPS))
	for {
		t0 := time.Now()
		sw, _, _ := metrics.Call(0)
		sh, _, _ := metrics.Call(1)
		W, H := int(sw), int(sh)
		hdc, _, _ := getDC.Call(0)
		mem, _, _ := createDC.Call(hdc)
		bmp, _, _ := createBmp.Call(hdc, sw, sh)
		sel.Call(mem, bmp)
		bitblt.Call(mem, 0, 0, sw, sh, hdc, 0, 0, 0x00CC0020)
		bi := bmi{Size: 40, W: int32(W), H: int32(-H), Planes: 1, BitCount: 32}
		buf := make([]byte, W*H*4)
		dibits.Call(mem, bmp, 0, sh, uintptr(unsafe.Pointer(&buf[0])), uintptr(unsafe.Pointer(&bi)), 0)
		delObj.Call(bmp)
		delDC.Call(mem)
		relDC.Call(0, hdc)
		tw := cfg.Width
		if tw <= 0 || tw > W {
			tw = W
		}
		th := H * tw / W
		img := image.NewRGBA(image.Rect(0, 0, tw, th))
		for y := 0; y < th; y++ {
			sy := y * H / th
			for x := 0; x < tw; x++ {
				sx := x * W / tw
				i := (sy*W + sx) * 4
				o := (y*tw + x) * 4
				img.Pix[o] = buf[i+2]
				img.Pix[o+1] = buf[i+1]
				img.Pix[o+2] = buf[i]
				img.Pix[o+3] = 255
			}
		}
		var pt struct{ X, Y int32 }
		cursor.Call(uintptr(unsafe.Pointer(&pt)))
		cx, cy := int(pt.X)*tw/W, int(pt.Y)*th/H
		for d := -8; d <= 8; d++ {
			for _, p := range [][2]int{{cx + d, cy}, {cx, cy + d}} {
				if p[0] >= 0 && p[0] < tw && p[1] >= 0 && p[1] < th {
					img.Set(p[0], p[1], color.RGBA{255, 60, 60, 255})
				}
			}
		}
		var bb bytes.Buffer
		if err := jpeg.Encode(&bb, img, &jpeg.Options{Quality: cfg.Quality}); err == nil {
			mu.Lock()
			latest = bb.Bytes()
			frames++
			screenW, screenH = W, H
			lastErr = ""
			mu.Unlock()
		}
		if d := interval - time.Since(t0); d > 0 {
			time.Sleep(d)
		}
	}
}
func input(w http.ResponseWriter, r *http.Request) {
	mu.Lock()
	on := remoteOn
	mu.Unlock()
	if !on {
		http.Error(w, "remote disabled", 403)
		return
	}
	var v struct {
		Type   string  `json:"type"`
		X, Y   float64 `json:"x"`
		Button string  `json:"button"`
		Delta  int     `json:"delta"`
		Key    string  `json:"key"`
		Text   string  `json:"text"`
	}
	// fix Y tag via second decode
	var raw map[string]json.RawMessage
	b, _ := readAll(r)
	json.Unmarshal(b, &raw)
	json.Unmarshal(b, &v)
	if y, ok := raw["y"]; ok {
		json.Unmarshal(y, &v.Y)
	}
	if runtime.GOOS != "windows" {
		http.Error(w, "windows only", 501)
		return
	}
	sw, _, _ := user32.NewProc("GetSystemMetrics").Call(0)
	sh, _, _ := user32.NewProc("GetSystemMetrics").Call(1)
	x, y := uintptr(v.X*float64(sw)), uintptr(v.Y*float64(sh))
	switch v.Type {
	case "move":
		user32.NewProc("SetCursorPos").Call(x, y)
	case "click":
		user32.NewProc("SetCursorPos").Call(x, y)
		down, up := uintptr(0x0002), uintptr(0x0004)
		if v.Button == "right" {
			down, up = 0x0008, 0x0010
		}
		user32.NewProc("mouse_event").Call(down, 0, 0, 0, 0)
		user32.NewProc("mouse_event").Call(up, 0, 0, 0, 0)
	case "scroll":
		user32.NewProc("mouse_event").Call(0x0800, 0, 0, uintptr(v.Delta), 0)
	case "key":
		vk := map[string]uintptr{"enter": 0x0D, "esc": 0x1B, "escape": 0x1B, "backspace": 0x08, "tab": 0x09, "space": 0x20}[strings.ToLower(v.Key)]
		if vk != 0 {
			user32.NewProc("keybd_event").Call(vk, 0, 0, 0)
			user32.NewProc("keybd_event").Call(vk, 0, 2, 0)
		}
	case "text":
		for _, ch := range v.Text {
			sendUnicode(uint16(ch))
		}
	}
	json.NewEncoder(w).Encode(map[string]bool{"ok": true})
}
func readAll(r *http.Request) ([]byte, error) {
	var bb bytes.Buffer
	_, e := bb.ReadFrom(r.Body)
	return bb.Bytes(), e
}
func sendUnicode(ch uint16) {
	type ki struct {
		Type        uint32
		_           uint32
		Vk, WScan   uint16
		Flags, Time uint32
		Extra       uintptr
		_           [8]byte
	}
	// INPUT_KEYBOARD=1, KEYEVENTF_UNICODE=4, KEYUP=2
	for _, flags := range []uint32{4, 4 | 2} {
		in := ki{Type: 1, WScan: ch, Flags: flags}
		user32.NewProc("SendInput").Call(1, uintptr(unsafe.Pointer(&in)), unsafe.Sizeof(in))
	}
}
func max(a, b int) int {
	if a > b {
		return a
	}
	return b
}

func proxyRoom(w http.ResponseWriter, r *http.Request, path string) {
	if cfg.RoomUpstream == "" {
		http.Error(w, "room upstream not configured", 503)
		return
	}
	u := strings.TrimRight(cfg.RoomUpstream, "/") + path
	sep := "?"
	if cfg.RoomToken != "" {
		u += "?token=" + cfg.RoomToken
		sep = "&"
	}
	if r.URL.RawQuery != "" {
		// forward query (e.g. since=N) minus caller's token
		q := r.URL.Query()
		q.Del("token")
		if len(q) > 0 {
			u += sep + q.Encode()
		}
	}
	req, _ := http.NewRequest(r.Method, u, r.Body)
	if ct := r.Header.Get("Content-Type"); ct != "" {
		req.Header.Set("Content-Type", ct)
	}
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		http.Error(w, "room upstream: "+err.Error(), 502)
		return
	}
	defer resp.Body.Close()
	for k, v := range resp.Header {
		for _, x := range v {
			w.Header().Add(k, x)
		}
	}
	w.WriteHeader(resp.StatusCode)
	io.Copy(w, resp.Body)
}
