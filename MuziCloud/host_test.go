package main

import (
	"bytes"
	"encoding/json"
	"mime/multipart"
	"net/http/httptest"
	"os"
	"path/filepath"
	"testing"
)

func TestAlbum(t *testing.T) {
	d := t.TempDir()
	os.Mkdir(filepath.Join(d, "Album"), 0700)
	os.WriteFile(filepath.Join(d, "Album", "song.mp3"), []byte("abcdefgh"), 0600)
	os.WriteFile(filepath.Join(d, "private.txt"), []byte("private"), 0600)
	config = filepath.Join(t.TempDir(), "test.conf")
	os.WriteFile(config, []byte("[muziread]\ntype = alias\nremote = "+d+"\n"), 0600)
	root = "exampletest"
	key = "mock"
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
	var list []Track
	json.Unmarshal(get("/songs", key).Body.Bytes(), &list)
	if len(list) != 1 || list[0].Name != "Album/song.mp3" {
		t.Fatal(list)
	}
	w := get("/stream/"+list[0].ID, key)
	if w.Code != 206 || w.Body.String() != "bcd" {
		t.Fatal(w)
	}
}
func TestUpload(t *testing.T) {
	d := t.TempDir()
	config = filepath.Join(t.TempDir(), "r.conf")
	os.WriteFile(config, []byte("[muziread]\ntype = alias\nremote = "+d+"\n"), 0600)
	t.Setenv("MUZI_OWNER_CODE", "01234567890123456789")
	send := func(code string) int {
		var buf bytes.Buffer
		m := multipart.NewWriter(&buf)
		m.WriteField("movie", "My Movie")
		c, _ := m.CreateFormFile("cover", "cover.jpg")
		c.Write([]byte{255, 216, 255, 1})
		a, _ := m.CreateFormFile("songs", "track.mp3")
		a.Write([]byte("ID3\x00abc"))
		m.Close()
		r := httptest.NewRequest("POST", "/album", &buf)
		r.Header.Set("Content-Type", m.FormDataContentType())
		r.Header.Set("X-Owner", code)
		w := httptest.NewRecorder()
		serve(w, r)
		return w.Code
	}
	if send("bad") != 403 {
		t.Fatal("auth")
	}
	if s := send(os.Getenv("MUZI_OWNER_CODE")); s != 201 {
		t.Fatal(s)
	}
	if len(tracks) != 1 || tracks[0].Cover == "" || tracks[0].Name != "My Movie/track.mp3" {
		t.Fatal(tracks)
	}
	if send(os.Getenv("MUZI_OWNER_CODE")) != 409 {
		t.Fatal("duplicate")
	}
}
