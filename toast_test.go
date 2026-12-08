package main

import (
	"bytes"
	"errors"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestWriteToastLogo(t *testing.T) {
	dir := filepath.Join(t.TempDir(), "assets")
	first := []byte("first embedded image")
	path, err := writeToastLogo(dir, first)
	if err != nil {
		t.Fatal(err)
	}
	again, err := writeToastLogo(dir, first)
	if err != nil || again != path {
		t.Fatalf("same content: path=%q err=%v", again, err)
	}
	if err := os.WriteFile(path, []byte("corrupted"), 0644); err != nil {
		t.Fatal(err)
	}
	if _, err := writeToastLogo(dir, first); err != nil {
		t.Fatal(err)
	}
	got, err := os.ReadFile(path)
	if err != nil || !bytes.Equal(got, first) {
		t.Fatalf("repair: content=%q err=%v", got, err)
	}
	updated, err := writeToastLogo(dir, []byte("updated embedded image"))
	if err != nil || updated == path {
		t.Fatalf("updated content must change icon URI: path=%q err=%v", updated, err)
	}
	// 旧通知可能还引用原路径，更新时不能删除旧资源。
	if _, err := os.Stat(path); err != nil {
		t.Fatalf("old asset removed: %v", err)
	}
}

func TestWriteToastLogoFailure(t *testing.T) {
	file := filepath.Join(t.TempDir(), "not-a-directory")
	if err := os.WriteFile(file, []byte("occupied"), 0644); err != nil {
		t.Fatal(err)
	}
	if _, err := writeToastLogo(file, logo256PNG); err == nil {
		t.Fatal("expected an error for an unusable asset directory")
	}
}

type fakeToastIdentity struct {
	values map[string]string
	failAt string
	err    error
}

func (key *fakeToastIdentity) SetExpandStringValue(name, value string) error {
	if name == key.failAt {
		return key.err
	}
	key.values[name] = value
	return nil
}

func TestRegisterToastIdentity(t *testing.T) {
	key := &fakeToastIdentity{values: make(map[string]string)}
	icon := filepath.Join(t.TempDir(), "logo.png")
	if err := registerToastIdentity(key, panelTitle, icon); err != nil {
		t.Fatal(err)
	}
	if len(key.values) != 2 || key.values["DisplayName"] != panelTitle || key.values["IconUri"] != icon {
		t.Fatalf("wrong source identity assets: %#v", key.values)
	}
}

func TestRegisterToastIdentityFailure(t *testing.T) {
	failure := errors.New("access denied")
	for _, name := range []string{"DisplayName", "IconUri"} {
		t.Run(name, func(t *testing.T) {
			key := &fakeToastIdentity{values: make(map[string]string), failAt: name, err: failure}
			err := registerToastIdentity(key, panelTitle, "icon.png")
			if !errors.Is(err, failure) {
				t.Fatalf("registration error not propagated: %v", err)
			}
			if name == "DisplayName" && len(key.values) != 0 {
				t.Fatalf("registration continued after failure: %#v", key.values)
			}
			if !strings.Contains(err.Error(), "register toast") {
				t.Fatalf("registration error lacks context: %v", err)
			}
		})
	}
}
