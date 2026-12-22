package main

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"net"
	"net/http/httptest"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

func TestDriveTypes(t *testing.T) {
	for _, c := range []struct{ mime, path, want string }{
		{"audio/mpeg", "Muzi/Devotional/Song", "audio/mpeg"},
		{"AUDIO/MP4; codecs=mp4a", "Song - Version.2", "audio/mp4"},
		{"image/jpeg", "picture.mp3", ""},
		{"video/mp4", "video", ""},
		{"text/plain", "notes.mp3", ""},
		{"audio/mpeg", "../outside", ""},
	} {
		if got := audioType(context.Background(), File{Path: c.path, Size: 1024, MimeType: c.mime}, nil); got != c.want {
			t.Fatalf("%s: %q", c.path, got)
		}
	}
	if sniffAudio([]byte("unrelated binary data")) != "" || sniffAudio([]byte("\xff\xfb\x90\x00not music")) != "" {
		t.Fatal("not audio")
	}
}

func TestExtensionlessPlayback(t *testing.T) {
	if _, err := exec.LookPath("ffmpeg"); err != nil {
		t.Skip("needs ffmpeg for generated test tracks")
	}
	dir := t.TempDir()
	album := filepath.Join(dir, "Muzi", "Devotional")
	if err := os.MkdirAll(album, 0700); err != nil {
		t.Fatal(err)
	}
	for i := 0; i < 4; i++ {
		filename := filepath.Join(album, fmt.Sprintf("Test %d - sample", i))
		args := []string{"-v", "error", "-f", "lavfi", "-i", fmt.Sprintf("sine=frequency=%d:duration=0.55", 300+i*40), "-b:a", "128k", "-f", "mp3"}
		if i%2 == 0 {
			args = append(args, "-id3v2_version", "0", "-write_xing", "0")
		}
		if out, err := exec.Command("ffmpeg", append(args, filename)...).CombinedOutput(); err != nil {
			t.Fatal(err, string(out))
		}
	}
	if err := os.WriteFile(filepath.Join(album, "private"), []byte("private text document"), 0600); err != nil {
		t.Fatal(err)
	}
	config = filepath.Join(t.TempDir(), "test.conf")
	if err := os.WriteFile(config, []byte("[muziread]\ntype = alias\nremote = "+dir+"\n"), 0600); err != nil {
		t.Fatal(err)
	}
	root, key = "exampletest", "mock"
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	loopback = ln.Addr().String()
	ln.Close()
	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()
	cmd := reader(ctx, t.TempDir())
	if err := cmd.Start(); err != nil {
		t.Fatal(err)
	}
	defer func() { cancel(); cmd.Wait() }()
	for i := 0; i < 100; i++ {
		if c, err := net.DialTimeout("tcp", loopback, time.Second); err == nil {
			c.Close()
			break
		}
		time.Sleep(50 * time.Millisecond)
	}
	if err := scan(); err != nil {
		t.Fatal(err)
	}
	get := func(path, rg string) *httptest.ResponseRecorder {
		req := httptest.NewRequest("GET", path, nil)
		req.Header.Set("X-Muzi", key)
		if rg != "" {
			req.Header.Set("Range", rg)
		}
		res := httptest.NewRecorder()
		serve(res, req)
		return res
	}
	var rows []Track
	if err := json.Unmarshal(get("/songs", "").Body.Bytes(), &rows); err != nil || len(rows) != 4 {
		t.Fatal(err, rows)
	}
	for _, row := range rows {
		if !strings.HasPrefix(row.Name, "Muzi/Devotional/Test ") {
			t.Fatal(row.Name)
		}
		path := "/stream/" + row.ID
		w := get(path, "")
		if w.Code != 200 || w.Header().Get("Content-Type") != "audio/mpeg" {
			t.Fatal(w.Code, w.Header())
		}
		seek := get(path, "bytes=150-359")
		if seek.Code != 206 || !bytes.Equal(seek.Body.Bytes(), w.Body.Bytes()[150:360]) {
			t.Fatal("seek failed")
		}
		decode := exec.Command("ffmpeg", "-v", "error", "-xerror", "-i", "pipe:0", "-f", "s16le", "pipe:1")
		decode.Stdin = w.Body
		if pcm, err := decode.Output(); err != nil || len(pcm) < 10000 {
			t.Fatal("decode", row.Name, err)
		}
	}
}
