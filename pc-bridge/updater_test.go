package main

import (
	"bytes"
	"crypto/sha256"
	"encoding/binary"
	"encoding/hex"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestBuildAppIconICOProducesValidMultiResPNGFrames(t *testing.T) {
	ico, err := BuildAppIconICO()
	if err != nil {
		t.Fatalf("BuildAppIconICO failed: %v", err)
	}
	if len(ico) < 6+16*3 {
		t.Fatalf("ico too small: %d bytes", len(ico))
	}
	if binary.LittleEndian.Uint16(ico[0:2]) != 0 || binary.LittleEndian.Uint16(ico[2:4]) != 1 {
		t.Fatalf("invalid ICONDIR header: %x", ico[0:4])
	}
	count := binary.LittleEndian.Uint16(ico[4:6])
	if count != 3 {
		t.Fatalf("expected 3 icon resolutions, got %d", count)
	}
	pngMagic := []byte{0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'}
	for i := 0; i < int(count); i++ {
		entry := ico[6+i*16 : 6+(i+1)*16]
		size := binary.LittleEndian.Uint32(entry[8:12])
		off := binary.LittleEndian.Uint32(entry[12:16])
		if int(off+size) > len(ico) || size < 16 {
			t.Fatalf("frame %d out of bounds: off=%d size=%d total=%d", i, off, size, len(ico))
		}
		if !bytes.HasPrefix(ico[off:off+size], pngMagic) {
			t.Fatalf("frame %d is not a valid PNG payload", i)
		}
	}
}

func TestCompareSemverAndAllowedUpdateURLs(t *testing.T) {
	cases := []struct {
		a, b string
		want int
	}{
		{"v2.15.0", "2.14.2", 1},
		{"2.15.0", "v2.15.0", 0},
		{"v2.14.2", "2.15.0", -1},
		{"v3.0.0", "2.99.99", 1},
		{"2.15.1-rc1", "2.15.0", 1},
	}
	for _, tc := range cases {
		if got := compareSemver(tc.a, tc.b); got != tc.want {
			t.Fatalf("compareSemver(%q, %q) = %d, want %d", tc.a, tc.b, got, tc.want)
		}
	}

	if !isAllowedUpdateURL("https://api.github.com/repos/pimentelleo/band9-custom-watchfaces/releases/latest", false) {
		t.Fatal("expected api.github.com to be allowed")
	}
	if !isAllowedUpdateURL("https://release-assets.githubusercontent.com/github-production-release-asset/foo.exe", false) {
		t.Fatal("expected release-assets.githubusercontent.com to be allowed")
	}
	for _, bad := range []string{
		"http://github.com/foo.exe",
		"https://evil.example.com/band9.exe",
		"https://github.com.evil.com/band9.exe",
		"file:///C:/Windows/System32/calc.exe",
	} {
		if isAllowedUpdateURL(bad, false) {
			t.Fatalf("expected %q to be blocked", bad)
		}
	}

	validHash := strings.Repeat("a", 64)
	if h, err := parseSha256Text(validHash + "  band9-pc-bridge-v2.16.0-windows-x64.exe\n"); err != nil || h != validHash {
		t.Fatalf("parseSha256Text failed: h=%q err=%v", h, err)
	}
	if _, err := parseSha256Text("not-a-hash"); err == nil {
		t.Fatal("expected error for malformed sha256")
	}
}

func TestUpdaterCheckDownloadVerifyAndRejectTampered(t *testing.T) {
	validExe := append([]byte("MZ"), bytes.Repeat([]byte("BAND9"), 64)...)
	validSum := sha256.Sum256(validExe)
	validHex := hex.EncodeToString(validSum[:])

	badExe := append([]byte("MZ"), bytes.Repeat([]byte("TAMPERED"), 32)...)
	nonPePayload := []byte("NOT_A_WINDOWS_PE_BINARY_AT_ALL")
	nonPeSum := sha256.Sum256(nonPePayload)
	nonPeHex := hex.EncodeToString(nonPeSum[:])

	var mode string
	var srv *httptest.Server
	srv = httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/latest":
			tag := "v2.16.0"
			if mode == "uptodate" {
				tag = "v2.15.0"
			}
			_ = json.NewEncoder(w).Encode(githubRelease{
				TagName: tag,
				HTMLURL: srv.URL + "/releases/" + tag,
				Assets: []githubAsset{
					{Name: "band9-pc-bridge-" + tag + "-windows-x64.exe", BrowserDownloadURL: srv.URL + "/asset.exe"},
					{Name: "band9-pc-bridge-" + tag + "-windows-x64.exe.sha256", BrowserDownloadURL: srv.URL + "/asset.sha256"},
				},
			})
		case "/asset.sha256":
			if mode == "nonpe" {
				_, _ = w.Write([]byte(nonPeHex + "  band9-pc-bridge-v2.16.0-windows-x64.exe\n"))
			} else {
				_, _ = w.Write([]byte(validHex + "  band9-pc-bridge-v2.16.0-windows-x64.exe\n"))
			}
		case "/asset.exe":
			switch mode {
			case "tampered":
				_, _ = w.Write(badExe)
			case "nonpe":
				_, _ = w.Write(nonPePayload)
			default:
				_, _ = w.Write(validExe)
			}
		default:
			http.NotFound(w, r)
		}
	}))
	defer srv.Close()

	newTestUpdater := func(tmpDir string, launched *string) *Updater {
		u := NewUpdater(nil)
		u.currentVersion = "2.15.0"
		u.apiURL = srv.URL + "/latest"
		u.allowInsecureTest = true
		u.tempDir = tmpDir
		u.launchFn = func(p string) error {
			*launched = p
			return nil
		}
		return u
	}

	// 1. Already up to date
	mode = "uptodate"
	var launched string
	u1 := newTestUpdater(t.TempDir(), &launched)
	st, err := u1.CheckNow(false)
	if err != nil || st.Status != "up_to_date" {
		t.Fatalf("expected up_to_date, got %+v err=%v", st, err)
	}

	// 2. Newer release available -> verified SHA-256 + MZ header -> launched!
	mode = "valid"
	tmp2 := t.TempDir()
	u2 := newTestUpdater(tmp2, &launched)
	st, err = u2.CheckNow(false)
	if err != nil || st.Status != "available" || st.LatestVersion != "2.16.0" {
		t.Fatalf("expected available 2.16.0, got %+v err=%v", st, err)
	}
	if err := u2.InstallUpdate(); err != nil {
		t.Fatalf("InstallUpdate failed: %v", err)
	}
	expectedPath := filepath.Join(tmp2, "band9-pc-bridge-v2.16.0-windows-x64.exe")
	if launched != expectedPath {
		t.Fatalf("expected launch of %q, got %q", expectedPath, launched)
	}
	if u2.State().Status != "installing" {
		t.Fatalf("expected installing state, got %q", u2.State().Status)
	}

	// 3. Tampered binary -> SHA-256 mismatch -> rejected & deleted, never launched!
	mode = "tampered"
	launched = ""
	tmp3 := t.TempDir()
	u3 := newTestUpdater(tmp3, &launched)
	_, _ = u3.CheckNow(false)
	if err := u3.InstallUpdate(); err == nil {
		t.Fatal("expected SHA-256 verification error for tampered exe")
	}
	if launched != "" {
		t.Fatalf("tampered binary must NEVER be launched, got %q", launched)
	}
	if _, statErr := os.Stat(filepath.Join(tmp3, "band9-pc-bridge-v2.16.0-windows-x64.exe")); !os.IsNotExist(statErr) {
		t.Fatal("tampered temp file was not deleted")
	}

	// 4. Non-PE binary (even with matching SHA-256) -> rejected & deleted!
	mode = "nonpe"
	launched = ""
	tmp4 := t.TempDir()
	u4 := newTestUpdater(tmp4, &launched)
	_, _ = u4.CheckNow(false)
	if err := u4.InstallUpdate(); err == nil {
		t.Fatal("expected PE header rejection error")
	}
	if launched != "" {
		t.Fatalf("non-PE payload must NEVER be launched, got %q", launched)
	}
}

func TestLocalUpdateEndpointEnforcesLoopbackAndHeader(t *testing.T) {
	cfgPath := filepath.Join(t.TempDir(), "config.json")
	cfgStore, err := LoadConfigStore(cfgPath)
	if err != nil {
		t.Fatalf("LoadConfigStore: %v", err)
	}
	srv := NewBridgeServer(cfgStore, &fakeAudio{volume: 50}, NewTeamsClient(cfgStore, nil), nil)
	h := srv.Handler()

	// Missing X-Band9-Local header (CSRF guard) -> 403
	req1 := httptest.NewRequest(http.MethodPost, "/local/update/check", nil)
	req1.RemoteAddr = "127.0.0.1:50000"
	rec1 := httptest.NewRecorder()
	h.ServeHTTP(rec1, req1)
	if rec1.Code != http.StatusForbidden {
		t.Fatalf("expected 403 without X-Band9-Local header, got %d", rec1.Code)
	}

	// Non-loopback LAN client -> 403 even with header
	req2 := httptest.NewRequest(http.MethodPost, "/local/update/check", nil)
	req2.RemoteAddr = "192.168.1.44:50000"
	req2.Header.Set("X-Band9-Local", "1")
	rec2 := httptest.NewRecorder()
	h.ServeHTTP(rec2, req2)
	if rec2.Code != http.StatusForbidden {
		t.Fatalf("expected 403 from LAN client, got %d", rec2.Code)
	}

	// Loopback + header -> 200
	req3 := httptest.NewRequest(http.MethodPost, "/local/update/check", nil)
	req3.RemoteAddr = "127.0.0.1:50000"
	req3.Header.Set("X-Band9-Local", "1")
	rec3 := httptest.NewRecorder()
	h.ServeHTTP(rec3, req3)
	if rec3.Code != http.StatusOK {
		t.Fatalf("expected 200 from loopback with header, got %d", rec3.Code)
	}
}
