package main

import (
	"encoding/json"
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
	os.WriteFile(filepath.Join(d, "Album", "cover.jpg"), []byte("test"), 0600)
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
}
