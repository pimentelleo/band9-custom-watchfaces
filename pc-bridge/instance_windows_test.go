//go:build windows

package main

import (
	"bytes"
	"encoding/binary"
	"os"
	"path/filepath"
	"testing"
)

func TestGenerateMSIXAssetsProducesAllStorePNGs(t *testing.T) {
	dir := t.TempDir()
	if err := GenerateMSIXAssets(dir); err != nil {
		t.Fatalf("GenerateMSIXAssets failed: %v", err)
	}
	pngMagic := []byte{0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'}
	required := []string{
		"StoreLogo.png",
		"StoreLogo.scale-200.png",
		"Square44x44Logo.png",
		"Square44x44Logo.scale-200.png",
		"Square44x44Logo.targetsize-48.png",
		"Square44x44Logo.targetsize-48_altform-unplated.png",
		"Square44x44Logo.targetsize-256_altform-unplated.png",
		"Square150x150Logo.png",
		"Square150x150Logo.scale-200.png",
		"Wide310x150Logo.png",
		"Wide310x150Logo.scale-200.png",
	}
	for _, name := range required {
		raw, err := os.ReadFile(filepath.Join(dir, name))
		if err != nil {
			t.Fatalf("missing generated asset %s: %v", name, err)
		}
		if !bytes.HasPrefix(raw, pngMagic) {
			t.Fatalf("%s is not a valid PNG", name)
		}
	}
	ico, err := BuildAppIconICO()
	if err != nil || len(ico) < 64 || binary.LittleEndian.Uint16(ico[2:4]) != 1 {
		t.Fatalf("BuildAppIconICO invalid: len=%d err=%v", len(ico), err)
	}
}

func TestWinRTListAppsMergesPresetsAndSeenApps(t *testing.T) {
	cfgStore, err := LoadConfigStore(filepath.Join(t.TempDir(), "config.json"))
	if err != nil {
		t.Fatalf("LoadConfigStore: %v", err)
	}
	cfgStore.RecordSeenNotifyApp("com.example.custom", "Custom App", true)
	cfgStore.SetNotifyAllowedApps([]string{"com.github.githubapp"})

	apps, err := ListWindowsNotifyApps(cfgStore)
	if err != nil {
		t.Fatalf("ListWindowsNotifyApps: %v", err)
	}
	if len(apps) < len(WellKnownDesktopApps) {
		t.Fatalf("expected presets + seen apps, got %d", len(apps))
	}
	if apps[0].ID != "com.github.githubapp" || !apps[0].Allowed {
		t.Fatalf("expected allowed GitHub app sorted first, got %+v", apps[0])
	}
}
