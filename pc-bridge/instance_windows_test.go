//go:build windows

package main

import (
	"bytes"
	"os"
	"path/filepath"
	"testing"
)

func TestCreateWindowsShortcutViaCOM(t *testing.T) {
	dir := t.TempDir()
	fakeExe := filepath.Join(dir, "band9-pc-bridge.exe")
	if err := os.WriteFile(fakeExe, []byte("MZ"), 0o755); err != nil {
		t.Fatalf("write fake exe: %v", err)
	}
	icoPath := filepath.Join(dir, "band9-pc-bridge.ico")
	if err := WriteAppIconICO(icoPath); err != nil {
		t.Fatalf("WriteAppIconICO: %v", err)
	}
	lnkPath := filepath.Join(dir, "Band 9 PC Bridge.lnk")
	if err := CreateWindowsShortcut(lnkPath, fakeExe, dir, icoPath, "Band 9 PC Bridge test"); err != nil {
		t.Fatalf("CreateWindowsShortcut failed: %v", err)
	}
	raw, err := os.ReadFile(lnkPath)
	if err != nil {
		t.Fatalf("read shortcut: %v", err)
	}
	// Standard MS-SHLLINK header: HeaderSize=0x4C + CLSID_ShellLink {00021401-0000-0000-C000-000000000046}
	lnkMagic := []byte{0x4C, 0x00, 0x00, 0x00, 0x01, 0x14, 0x02, 0x00}
	if !bytes.HasPrefix(raw, lnkMagic) {
		t.Fatalf("created .lnk missing MS-SHLLINK magic header, got %x", raw[:min(16, len(raw))])
	}
}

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

func TestListWindowsNotifyAppsReadsLiveWpnDB(t *testing.T) {
	cfgStore, err := LoadConfigStore(filepath.Join(t.TempDir(), "config.json"))
	if err != nil {
		t.Fatalf("LoadConfigStore: %v", err)
	}
	apps, err := ListWindowsNotifyApps(cfgStore)
	if err != nil {
		t.Skipf("wpndatabase.db unavailable in this environment: %v", err)
	}
	if len(apps) == 0 {
		t.Fatal("expected at least one Windows notification handler from wpndatabase.db")
	}
}
