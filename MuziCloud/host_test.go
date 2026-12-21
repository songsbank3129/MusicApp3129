package main

import (
	"context"
	"encoding/json"
	"net"
	"net/http/httptest"
	"os"
	"path/filepath"
	"testing"
	"time"
)

func TestAlbum(t *testing.T) {
	d := t.TempDir()
	os.Mkdir(filepath.Join(d, "Album"), 0700)
	os.WriteFile(filepath.Join(d, "Album", "song.mp3"), []byte("abcdefgh"), 0600)
	os.WriteFile(filepath.Join(d, "private.txt"), []byte("private"), 0600)
	os.WriteFile(filepath.Join(d, "Album", "cover.jpg"), []byte("test"), 0600)
	config = filepath.Join(t.TempDir(), "test.conf")
	os.WriteFile(config, []byte("[muziread]\ntype = alias\nremote = "+d+"\n"), 0600)
	root = "exampletest"
	key = "mock"
	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	loopback = ln.Addr().String()
	ln.Close()
	cmd := reader(ctx, t.TempDir())
	if err := cmd.Start(); err != nil {
		t.Fatal(err)
	}
	defer func() { cancel(); cmd.Wait() }()
	for i := 0; i < 60; i++ {
		if c, e := net.Dial("tcp", loopback); e == nil {
			c.Close()
			break
		}
		time.Sleep(50 * time.Millisecond)
	}
	if err := scan(); err != nil {
		t.Fatal(err)
	}
	get := func(path, auth string) *httptest.ResponseRecorder {
		r := httptest.NewRequest("GET", path, nil)
		r.Header.Set("X-Muzi", auth)
		r.Header.Set("Range", "bytes=1-3")
		w := httptest.NewRecorder()
		serve(w, r)
		return w
	}
	if get("/songs", "").Code != 404 {
		t.Fatal("unauthorized")
	}
	if get("/album", key).Code != 404 {
		t.Fatal("unexpected upload route")
	}
	var list []Track
	json.Unmarshal(get("/songs", key).Body.Bytes(), &list)
	if len(list) != 1 || list[0].Cover == "" || list[0].Name != "Album/song.mp3" {
		t.Fatal(list)
	}
	w := get("/stream/"+list[0].ID, key)
	if w.Code != 206 || w.Body.String() != "bcd" {
		t.Fatal(w)
	}
	for _, id := range []string{list[0].ID, list[0].Cover} {
		start := time.Now()
		req := httptest.NewRequest("GET", "/stream/"+id, nil)
		req.Header.Set("X-Muzi", key)
		res := httptest.NewRecorder()
		serve(res, req)
		if res.Code != 200 || res.Body.Len() == 0 {
			t.Fatal(res.Code)
		}
		t.Log("Full read", res.Body.Len(), time.Since(start))
	}
}

func TestDriveAuth(t *testing.T) {
	file := filepath.Join(t.TempDir(), "muzi-drive.json")
	token := `{"refresh_token":"test"}`
	if value, err := driveAuth(file, token); err != nil || value != "token = "+token {
		t.Fatal("missing token fallback")
	}
	if err := os.WriteFile(file, []byte("{}"), 0600); err != nil {
		t.Fatal(err)
	}
	if _, err := driveAuth(file, token); err == nil {
		t.Fatal("invalid secret must not fall back")
	}
	sample := `{"type":"service_account","client_email":"reader@example.iam.gserviceaccount.com","private_key":"-----BEGIN PRIVATE KEY-----","token_uri":"https://oauth2.googleapis.com/token"}`
	if err := os.WriteFile(file, []byte(sample), 0600); err != nil {
		t.Fatal(err)
	}
	for _, old := range []string{"", token} {
		if value, err := driveAuth(file, old); err != nil || value != "service_account_file = "+file {
			t.Fatal("service account selection failed")
		}
	}
}
