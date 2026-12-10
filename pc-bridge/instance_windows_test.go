//go:build windows

package main

import (
	"path/filepath"
	"testing"
)

func TestIsSafeCleanupPath(t *testing.T) {
	allowed := []string{
		`C:\Users\alice\Downloads\band9-pc-bridge-v2.14.1-windows-x64.exe`,
		`C:\Users\alice\AppData\Local\Temp\band9-pc-bridge-test.exe`,
	}
	for _, p := range allowed {
		if !isSafeCleanupPath(p) {
			t.Fatalf("expected %q to be allowed for cleanup", p)
		}
	}

	blocked := []string{
		"",
		canonicalInstallPath(),
		`C:\Users\alice\Downloads\other-app.exe`,
		`C:\Users\alice\Downloads\band9-pc-bridge-v2.14.1.zip`,
		`C:\Users\alice\projetos\band9-active-face-uploader\pc-bridge\band9-pc-bridge.exe`,
		filepath.Join(`C:\Program Files`, "Band9", "band9-pc-bridge.exe"),
	}
	for _, p := range blocked {
		if isSafeCleanupPath(p) {
			t.Fatalf("expected %q to be blocked from cleanup", p)
		}
	}
}
