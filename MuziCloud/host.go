package main

import (
	"bytes"
	"context"
	"crypto/sha256"
	"encoding/json"
	"fmt"
	"io"
	"log"
	"mime"
	"net/http"
	"net/url"
	"os"
	"os/exec"
	"os/signal"
	"path/filepath"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"time"
)

type Track struct {
	ID    string `json:"id"`
	Name  string `json:"name"`
	Cover string `json:"cover,omitempty"`
}
type File struct {
	Path     string
	Size     int64
	MimeType string
	ModTime  string
}

var mu sync.RWMutex
var tracks []Track
var files map[string]File
var config, root, key string

func args() []string {
	return []string{"--config", config, "--drive-root-folder-id", root, "--drive-skip-shortcuts"}
}

// The scan loop is serial. Only keep results for unchanged files from the last scan.
var probes = make(map[File]string)

func audioType(ctx context.Context, f File, next map[File]string) string {
	if f.Size <= 0 || !filepath.IsLocal(f.Path) || filepath.Clean(f.Path) != f.Path {
		return ""
	}
	kind, _, _ := mime.ParseMediaType(f.MimeType)
	if strings.HasPrefix(kind, "audio/") {
		return kind
	}
	if kind != "application/octet-stream" && f.MimeType != "" {
		return ""
	}
	// Drive may know neither an extension nor a MIME type. Do not expose
	// arbitrary binary files as audio. Inspect a bounded prefix via the read-only mount.
	if typ, ok := probes[f]; ok && f.ModTime != "" {
		next[f] = typ
		return typ
	}
	if ctx.Err() != nil {
		return ""
	}
	sample, err := readPrefix(ctx, f)
	if err != nil {
		// Retry transient failures on the next scan.
		return ""
	}
	typ := sniffAudio(sample)
	next[f] = typ
	return typ
}

func readPrefix(ctx context.Context, f File) ([]byte, error) {
	ctx, cancel := context.WithTimeout(ctx, 6*time.Second)
	defer cancel()
	n := min(f.Size, int64(4096))
	target := url.URL{Scheme: "http", Host: loopback, Path: "/" + f.Path}
	req, err := http.NewRequestWithContext(ctx, "GET", target.String(), nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("Range", fmt.Sprintf("bytes=0-%d", n-1))
	res, err := audioClient.Do(req)
	if err != nil {
		return nil, err
	}
	defer res.Body.Close()
	if res.StatusCode != 206 || res.ContentLength != n || res.Header.Get("Content-Range") != fmt.Sprintf("bytes 0-%d/%d", n-1, f.Size) {
		return nil, fmt.Errorf("unexpected probe response")
	}
	b := make([]byte, n)
	_, err = io.ReadFull(res.Body, b)
	return b, err
}

func sniffAudio(b []byte) string {
	if len(b) < 12 {
		return ""
	}
	switch {
	case bytes.HasPrefix(b, []byte("ID3")) && b[3] >= 2 && b[3] <= 4 && (b[6]|b[7]|b[8]|b[9]) < 128:
		return "audio/mpeg"
	case bytes.HasPrefix(b, []byte("fLaC")) && b[4]&127 == 0 && b[7] == 34:
		return "audio/flac"
	case string(b[4:12]) == "ftypM4A ":
		return "audio/mp4"
	case string(b[:4]) == "RIFF" && string(b[8:12]) == "WAVE":
		return "audio/wav"
	case string(b[:4]) == "OggS" && (bytes.Contains(b, []byte("OpusHead")) || bytes.Contains(b, []byte("\x01vorbis"))):
		return "audio/ogg"
	}
	// Untagged MP3: require two consecutive Layer III frames, not just a sync byte.
	frame := mp3FrameSize(b)
	if frame > 0 && frame+4 <= len(b) && mp3FrameSize(b[frame:]) > 0 &&
		b[1]&0xfe == b[frame+1]&0xfe && b[2]&12 == b[frame+2]&12 {
		return "audio/mpeg"
	}
	return ""
}

func mp3FrameSize(b []byte) int {
	if len(b) < 4 || b[0] != 255 || b[1]&0xe6 != 0xe2 {
		return 0
	}
	version, rate, index := b[1]>>3&3, b[2]>>2&3, b[2]>>4
	if version == 1 || rate == 3 || index == 0 || index == 15 {
		return 0
	}
	hz := [...]int{44100, 48000, 32000}[rate]
	kbps := [...]int{0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320}[index]
	if version != 3 {
		kbps = [...]int{0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160}[index]
	}
	if version == 0 {
		hz /= 2
	}
	return 144000*kbps/hz + int(b[2]>>1&1)
}

func scan() error {
	ctx, cancel := context.WithTimeout(context.Background(), 90*time.Second)
	defer cancel()
	c := exec.CommandContext(ctx, "rclone", append(args(), "lsjson", "muziread:", "-R", "--files-only", "--drive-skip-gdocs")...)
	c.Stderr = os.Stderr
	data, e := c.Output()
	if e != nil {
		return e
	}
	var items []File
	if err := json.Unmarshal(data, &items); err != nil {
		return err
	}
	// A large number of unknown files must not stall normal library updates.
	probeCtx, stop := context.WithTimeout(ctx, 15*time.Second)
	defer stop()
	next := make(map[File]string)
	m := map[string]File{}
	ts := []Track{}
	covers := map[string]string{}
	for _, f := range items {
		if filepath.Base(f.Path) == "cover.jpg" && f.MimeType == "image/jpeg" {
			id := fmt.Sprintf("%x", sha256.Sum256([]byte(f.Path)))
			m[id] = f
			covers[filepath.Dir(f.Path)] = id
		}
	}
	for _, f := range items {
		f.MimeType = audioType(probeCtx, f, next)
		if f.MimeType == "" {
			continue
		}
		id := fmt.Sprintf("%x", sha256.Sum256([]byte(f.Path)))
		m[id] = f
		ts = append(ts, Track{id, f.Path, covers[filepath.Dir(f.Path)]})
	}
	if err := ctx.Err(); err != nil {
		return err
	}
	probes = next
	mu.Lock()
	files = m
	tracks = ts
	mu.Unlock()
	log.Println(len(ts), "songs")
	return nil
}

var slots = make(chan struct{}, 4)

func serve(w http.ResponseWriter, r *http.Request) {
	if r.URL.Path == "/health" {
		mu.RLock()
		ready := tracks != nil
		mu.RUnlock()
		if ready {
			w.Write([]byte("Ready - Drive indexed"))
		} else {
			w.Write([]byte("Server running - waiting for Drive"))
		}
		return
	}
	if r.Header.Get("X-Muzi") != key || (r.Method != "GET" && r.Method != "HEAD") {
		http.NotFound(w, r)
		return
	}
	w.Header().Set("Cache-Control", "no-store")
	if r.URL.Path == "/songs" {
		mu.RLock()
		list := tracks
		mu.RUnlock()
		if list == nil {
			select {
			case <-firstIndex:
				mu.RLock()
				list = tracks
				mu.RUnlock()
			case <-r.Context().Done():
				return
			case <-time.After(30 * time.Second):
				http.Error(w, "Drive unavailable", 503)
				return
			}
		}
		w.Header().Set("Content-Type", "application/json")
		json.NewEncoder(w).Encode(list)
		return
	}
	mu.RLock()
	f, ok := files[strings.TrimPrefix(r.URL.Path, "/stream/")]
	mu.RUnlock()
	if !ok || !strings.HasPrefix(r.URL.Path, "/stream/") {
		http.NotFound(w, r)
		return
	}
	start, end := int64(0), f.Size-1
	status := 200
	if rg := r.Header.Get("Range"); rg != "" {
		a, b, found := strings.Cut(strings.TrimPrefix(rg, "bytes="), "-")
		var err error
		start, err = strconv.ParseInt(a, 10, 64)
		if err == nil && b != "" {
			end, err = strconv.ParseInt(b, 10, 64)
		}
		if end >= f.Size {
			end = f.Size - 1
		}
		if err != nil || !found || !strings.HasPrefix(rg, "bytes=") || start < 0 || start > end {
			w.Header().Set("Content-Range", fmt.Sprintf("bytes */%d", f.Size))
			w.WriteHeader(416)
			return
		}
		status = 206
		w.Header().Set("Content-Range", fmt.Sprintf("bytes %d-%d/%d", start, end, f.Size))
	}
	count := end - start + 1
	w.Header().Set("Accept-Ranges", "bytes")
	w.Header().Set("Content-Type", f.MimeType)
	if r.Method == "HEAD" {
		w.Header().Set("Content-Length", fmt.Sprint(count))
		w.WriteHeader(status)
		return
	}
	select {
	case slots <- struct{}{}:
		defer func() { <-slots }()
	case <-r.Context().Done():
		return
	case <-time.After(8 * time.Second):
		http.Error(w, "Busy", 503)
		return
	}
	target := url.URL{Scheme: "http", Host: loopback, Path: "/" + f.Path}
	req, err := http.NewRequestWithContext(r.Context(), "GET", target.String(), nil)
	if err != nil {
		http.Error(w, "Invalid path", 500)
		return
	}
	if status == 206 {
		req.Header.Set("Range", fmt.Sprintf("bytes=%d-%d", start, end))
	}
	res, err := audioClient.Do(req)
	if err != nil {
		http.Error(w, "Drive stream unavailable", 502)
		return
	}
	defer res.Body.Close()
	if res.StatusCode != status || res.ContentLength != count || status == 206 && res.Header.Get("Content-Range") != w.Header().Get("Content-Range") {
		http.Error(w, "Drive file unavailable", 502)
		return
	}
	w.Header().Set("Content-Length", fmt.Sprint(count))
	w.WriteHeader(status)
	io.Copy(w, res.Body)
}

var firstIndex = make(chan struct{})
var loopback = "127.0.0.1:18739"
var audioClient = &http.Client{Transport: &http.Transport{ResponseHeaderTimeout: 35 * time.Second, DisableCompression: true}, CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }}

func reader(ctx context.Context, cache string) *exec.Cmd {
	cmd := exec.CommandContext(ctx, "rclone", append(args(), "serve", "http", "muziread:", "--addr", loopback, "--read-only", "--cache-dir", cache, "--vfs-cache-mode", "full", "--vfs-cache-max-size", "256M", "--vfs-cache-max-age", "30m", "--buffer-size", "512K", "--dir-cache-time", "45s", "--poll-interval", "0", "--vfs-read-chunk-size", "1M")...)
	cmd.Stderr = os.Stderr
	return cmd
}
func main() {
	root = strings.TrimSpace(os.Getenv("FOLDER_ID"))
	key = strings.TrimSpace(os.Getenv("MUZI_KEY"))
	token := strings.TrimSpace(os.Getenv("DRIVE_TOKEN"))
	if !regexp.MustCompile("^[A-Za-z0-9_-]{10,}$").MatchString(root) || !regexp.MustCompile("^[a-f0-9]{48}$").MatchString(key) {
		log.Fatal("Invalid FOLDER_ID or MUZI_KEY")
	}
	auth, err := driveAuth("/etc/secrets/muzi-drive.json", token)
	if err != nil {
		log.Fatal(err)
	}
	tmp, err := os.CreateTemp("", "muzi-*.conf")
	if err != nil {
		log.Fatal(err)
	}
	config = tmp.Name()
	defer os.Remove(config)
	if _, err = fmt.Fprintf(tmp, "[muziread]\ntype = drive\nscope = drive.readonly\n%s\n", auth); err != nil {
		log.Fatal(err)
	}
	tmp.Close()
	os.Unsetenv("DRIVE_TOKEN")
	os.Unsetenv("MUZI_KEY")
	port := os.Getenv("PORT")
	if port == "" {
		port = "10000"
	}
	ctx, cancel := signal.NotifyContext(context.Background(), os.Interrupt)
	defer cancel()
	cache, err := os.MkdirTemp("", "muzi-audio-")
	if err != nil {
		log.Fatal(err)
	}
	defer os.RemoveAll(cache)
	go func() {
		for ctx.Err() == nil {
			err := reader(ctx, cache).Run()
			if ctx.Err() != nil {
				return
			}
			log.Println("Drive reader restarting", err)
			time.Sleep(5 * time.Second)
		}
	}()
	go func() {
		var once sync.Once
		for ctx.Err() == nil {
			delay := 2 * time.Minute
			if err := scan(); err != nil {
				log.Println("Drive index failed, check Drive credentials, folder sharing and FOLDER_ID", err)
				delay = 20 * time.Second
			} else {
				once.Do(func() { close(firstIndex) })
			}
			select {
			case <-ctx.Done():
				return
			case <-time.After(delay):
			}
		}
	}()
	srv := &http.Server{Addr: ":" + port, Handler: http.HandlerFunc(serve), ReadHeaderTimeout: 10 * time.Second}
	go func() { <-ctx.Done(); srv.Close() }()
	log.Println("Muzi cloud ready")
	log.Print(srv.ListenAndServe())
}

// Prefer a dedicated Viewer account. Never fall back to user credentials
// if an explicitly configured service account file fails to load.
func driveAuth(file, token string) (string, error) {
	b, err := os.ReadFile(file)
	if err == nil {
		var sa struct {
			Type       string `json:"type"`
			Email      string `json:"client_email"`
			PrivateKey string `json:"private_key"`
			TokenURI   string `json:"token_uri"`
		}
		if json.Unmarshal(b, &sa) != nil || sa.Type != "service_account" || !strings.HasSuffix(sa.Email, ".iam.gserviceaccount.com") || !strings.HasPrefix(sa.PrivateKey, "-----BEGIN PRIVATE KEY-----") || sa.TokenURI != "https://oauth2.googleapis.com/token" {
			return "", fmt.Errorf("Invalid muzi-drive.json. Use the original Google service account JSON file")
		}
		return "service_account_file = " + file, nil
	}
	if !os.IsNotExist(err) {
		return "", fmt.Errorf("Cannot read muzi-drive.json")
	}
	var creds map[string]any
	if json.Unmarshal([]byte(token), &creds) != nil {
		return "", fmt.Errorf("Provide muzi-drive.json or DRIVE_TOKEN")
	}
	if refresh, ok := creds["refresh_token"].(string); !ok || refresh == "" {
		return "", fmt.Errorf("Invalid DRIVE_TOKEN")
	}
	safe, _ := json.Marshal(creds)
	return "token = " + string(safe), nil
}
