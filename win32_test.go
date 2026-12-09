package main

import (
	"fmt"
	"os"
	"testing"
	"time"

	"golang.org/x/sys/windows"
)

func TestCopyUTF16Fixed(t *testing.T) {
	var dst [4]uint16
	copyUTF16Fixed(dst[:], "abcdef")
	if dst[3] != 0 {
		t.Fatal("truncated string is not null-terminated")
	}
	if got := windows.UTF16ToString(dst[:]); got != "abc" {
		t.Fatalf("truncated string = %q, want %q", got, "abc")
	}
	var one [1]uint16
	copyUTF16Fixed(one[:], "x")
	if one[0] != 0 {
		t.Fatal("single-cell buffer must remain null")
	}
}

func TestLaunchEventAutoResets(t *testing.T) {
	name := fmt.Sprintf(`Local\TailscaleZH-test-%d-%d`, os.Getpid(), time.Now().UnixNano())
	h, err := createLaunchEvent(name)
	if err != nil {
		t.Fatal(err)
	}
	defer windows.CloseHandle(h)
	second, err := createLaunchEvent(name)
	if err != nil {
		t.Fatalf("reopen existing launch event: %v", err)
	}
	defer windows.CloseHandle(second)
	for i := 0; i < 3; i++ {
		if err := windows.SetEvent(second); err != nil {
			t.Fatal(err)
		}
		if r, err := windows.WaitForSingleObject(h, 100); err != nil || r != windows.WAIT_OBJECT_0 {
			t.Fatalf("signal %d: result=%d err=%v", i, r, err)
		}
		if r, err := windows.WaitForSingleObject(h, 0); err != nil || r != uint32(windows.WAIT_TIMEOUT) {
			t.Fatalf("event did not reset: result=%d err=%v", r, err)
		}
	}
}
