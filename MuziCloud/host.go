package main

import (
	"context"
	"crypto/sha256"
	"encoding/json"
	"fmt"
	"io"
	"log"
	"net/http"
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
}

var mu sync.RWMutex
var tracks []Track
var files map[string]File
var config, root, key string

func args() []string {
	return []string{"--config", config, "--drive-root-folder-id", root, "--drive-skip-shortcuts"}
}
func scan() error {
	c := exec.Command("rclone", append(args(), "lsjson", "muziread:", "-R", "--files-only", "--include-from", "audio.txt", "--ignore-case")...)
	c.Stderr = os.Stderr
	data, e := c.Output()
	if e != nil {
		return e
	}
	var items []File
	if err := json.Unmarshal(data, &items); err != nil {
		return err
	}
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
		if f.Size <= 0 || !strings.HasPrefix(f.MimeType, "audio/") {
			continue
		}
		id := fmt.Sprintf("%x", sha256.Sum256([]byte(f.Path)))
		m[id] = f
		ts = append(ts, Track{id, f.Path, covers[filepath.Dir(f.Path)]})
	}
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
		w.Write([]byte("Ready"))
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
	w.Header().Set("Content-Length", fmt.Sprint(count))
	if r.Method == "HEAD" {
		w.WriteHeader(status)
		return
	}
	select {
	case slots <- struct{}{}:
		defer func() { <-slots }()
	default:
		w.Header().Del("Content-Length")
		w.WriteHeader(503)
		return
	}
	cmd := exec.CommandContext(r.Context(), "rclone", append(args(), "cat", "muziread:"+f.Path, "--offset", fmt.Sprint(start), "--count", fmt.Sprint(count))...)
	cmd.Stderr = os.Stderr
	out, err := cmd.StdoutPipe()
	if err != nil || cmd.Start() != nil {
		w.WriteHeader(502)
		return
	}
	w.WriteHeader(status)
	_, err = io.Copy(w, out)
	if err != nil {
		cmd.Process.Kill()
	}
	cmd.Wait()
}
func main() {
	root = strings.TrimSpace(os.Getenv("FOLDER_ID"))
	key = strings.TrimSpace(os.Getenv("MUZI_KEY"))
	token := strings.TrimSpace(os.Getenv("DRIVE_TOKEN"))
	if !regexp.MustCompile("^[A-Za-z0-9_-]{10,}$").MatchString(root) || !regexp.MustCompile("^[a-f0-9]{48}$").MatchString(key) {
		log.Fatal("Invalid FOLDER_ID or MUZI_KEY")
	}
	var credentials map[string]interface{}
	if json.Unmarshal([]byte(token), &credentials) != nil || credentials["refresh_token"] == nil {
		log.Fatal("Invalid DRIVE_TOKEN")
	}
	safe, _ := json.Marshal(credentials)
	tmp, err := os.CreateTemp("", "muzi-*.conf")
	if err != nil {
		log.Fatal(err)
	}
	config = tmp.Name()
	defer os.Remove(config)
	if _, err = fmt.Fprintf(tmp, "[muziread]\ntype = drive\nscope = drive.readonly\ntoken = %s\n", safe); err != nil {
		log.Fatal(err)
	}
	tmp.Close()
	os.Unsetenv("DRIVE_TOKEN")
	os.Unsetenv("MUZI_KEY")
	port := os.Getenv("PORT")
	if port == "" {
		port = "10000"
	}
	if err := scan(); err != nil {
		log.Fatal(err)
	}
	ctx, cancel := signal.NotifyContext(context.Background(), os.Interrupt)
	defer cancel()
	go func() {
		for {
			time.Sleep(2 * time.Minute)
			if err := scan(); err != nil {
				log.Println(err)
			}
		}
	}()
	srv := &http.Server{Addr: ":" + port, Handler: http.HandlerFunc(serve), ReadHeaderTimeout: 10 * time.Second}
	go func() { <-ctx.Done(); srv.Close() }()
	log.Println("Muzi cloud ready")
	log.Print(srv.ListenAndServe())
}
