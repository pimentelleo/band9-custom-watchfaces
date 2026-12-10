package main

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"testing"
)

type fakeAudio struct {
	muted     bool
	inUse     bool
	volume    int
	lastMedia string
}

func (f *fakeAudio) InspectMics() (MicSnapshot, error) {
	act := 0
	if f.inUse {
		act = 1
	}
	return MicSnapshot{Muted: f.muted, InUse: f.inUse, ActiveMicCount: act, TotalMicCount: 2}, nil
}
func (f *fakeAudio) GetMicMuted() (bool, error)  { return f.muted, nil }
func (f *fakeAudio) SetMicMuted(m bool) error    { f.muted = m; return nil }
func (f *fakeAudio) ToggleMicMuted() (bool, error) {
	f.muted = !f.muted
	return f.muted, nil
}
func (f *fakeAudio) GetMasterVolume() (int, error) { return f.volume, nil }
func (f *fakeAudio) SetMasterVolume(p int) error {
	if p < 0 {
		p = 0
	} else if p > 100 {
		p = 100
	}
	f.volume = p
	return nil
}
func (f *fakeAudio) SendMediaKey(a string) error { f.lastMedia = a; return nil }

func TestPinAuthMicToggleVolumeMediaAndLoopbackGuard(t *testing.T) {
	tmpCfg := filepath.Join(t.TempDir(), "config.json")
	cs, err := LoadConfigStore(tmpCfg)
	if err != nil {
		t.Fatalf("LoadConfigStore failed: %v", err)
	}
	pin := cs.Get().Pin
	if len(pin) != 9 || pin[4] != '-' {
		t.Fatalf("unexpected generated PIN format: %q", pin)
	}

	audio := &fakeAudio{muted: false, volume: 40}
	teams := NewTeamsClient(cs, nil)
	srv := NewBridgeServer(cs, audio, teams, nil)
	h := srv.Handler()

	// 1. Unauthorized LAN API call must return 401
	req := httptest.NewRequest(http.MethodGet, "/api/status", nil)
	rec := httptest.NewRecorder()
	h.ServeHTTP(rec, req)
	if rec.Code != http.StatusUnauthorized {
		t.Fatalf("expected 401 without token, got %d", rec.Code)
	}

	// 2. Non-loopback client cannot read localhost PIN dashboard
	reqLanDash := httptest.NewRequest(http.MethodGet, "/", nil)
	reqLanDash.RemoteAddr = "192.168.1.44:54321"
	recLanDash := httptest.NewRecorder()
	h.ServeHTTP(recLanDash, reqLanDash)
	if recLanDash.Code != http.StatusForbidden {
		t.Fatalf("expected 403 for non-loopback dashboard, got %d", recLanDash.Code)
	}

	// 3. Authorized toggle mic (accepts normalized PIN without dash / lowercase)
	reqToggle := httptest.NewRequest(http.MethodPost, "/api/mic/toggle", nil)
	reqToggle.Header.Set("X-Band9-Token", normalizePin(pin))
	recToggle := httptest.NewRecorder()
	h.ServeHTTP(recToggle, reqToggle)
	if recToggle.Code != http.StatusOK {
		t.Fatalf("expected 200 on toggle, got %d", recToggle.Code)
	}
	var st StatusResponse
	if err := json.Unmarshal(recToggle.Body.Bytes(), &st); err != nil {
		t.Fatalf("decode status: %v", err)
	}
	if !st.MicMuted || !st.EffectiveMuted || st.ActiveSource != "windows" {
		t.Fatalf("expected mic muted after toggle, got %+v", st)
	}

	// 4. Volume & media key control
	reqVol := httptest.NewRequest(http.MethodPost, "/api/volume?percent=75", nil)
	reqVol.Header.Set("X-Band9-Token", pin)
	recVol := httptest.NewRecorder()
	h.ServeHTTP(recVol, reqVol)
	if recVol.Code != http.StatusOK || audio.volume != 75 {
		t.Fatalf("expected volume 75, got code=%d vol=%d", recVol.Code, audio.volume)
	}

	reqMedia := httptest.NewRequest(http.MethodPost, "/api/media?action=next", nil)
	reqMedia.Header.Set("X-Band9-Token", pin)
	recMedia := httptest.NewRecorder()
	h.ServeHTTP(recMedia, reqMedia)
	if recMedia.Code != http.StatusOK || audio.lastMedia != "next" {
		t.Fatalf("expected media next, got code=%d last=%q", recMedia.Code, audio.lastMedia)
	}

	// 5. Active mic in use (e.g. Teams / Discord detected via WASAPI session PID without Teams API)
	audio.inUse = true
	stActiveMic := srv.BuildStatus("")
	if !stActiveMic.MicInUse || stActiveMic.ActiveSource != "active-mic" || stActiveMic.ActiveMicCount != 1 {
		t.Fatalf("expected active-mic state, got %+v", stActiveMic)
	}

	// 6. Teams meeting message updates state and persists tokenRefresh
	teams.handleMessage([]byte(`{"tokenRefresh":"tok_abc_123","meetingUpdate":{"meetingState":{"isInMeeting":true,"isMuted":true,"isHandRaised":false},"meetingPermissions":{"canToggleMute":true,"canToggleHand":true}}}`))
	stTeams := srv.BuildStatus("")
	if !stTeams.TeamsInMeeting || !stTeams.TeamsMuted || stTeams.ActiveSource != "teams" {
		t.Fatalf("expected active teams meeting state, got %+v", stTeams)
	}
	if cs.Get().TeamsToken != "tok_abc_123" {
		t.Fatalf("expected Teams token persisted, got %q", cs.Get().TeamsToken)
	}

	// 7. RFC 6455 Sec-WebSocket-Accept standard test vector
	const rfcAccept = "s3pPLMBiTxaQ9kYGzzhZRbK+xOo="
	if got := wsComputeAccept("dGhlIHNhbXBsZSBub25jZQ=="); got != rfcAccept {
		t.Fatalf("wsComputeAccept mismatch: got %q want %q", got, rfcAccept)
	}

	// 8. Pure-Go ISO/IEC 18004 QR Code SVG generator for realistic pairing URI
	pairURI := "band9pc://pair?h=192.168.100.11&k=4F8K92QX&m=AABBCCDDEEFF&n=DESKTOP-LEO&p=8942"
	mat, err := EncodeQRMatrix(pairURI)
	if err != nil {
		t.Fatalf("EncodeQRMatrix failed: %v", err)
	}
	if len(mat) < 33 || len(mat) != len(mat[0]) {
		t.Fatalf("unexpected QR matrix size: %d", len(mat))
	}
	// Finder pattern corners must be dark
	if !mat[0][0] || !mat[3][3] || !mat[0][len(mat)-1] || !mat[len(mat)-1][0] {
		t.Fatalf("QR finder pattern missing dark modules")
	}
	svg := RenderQRSVG(pairURI, 210)
	if len(svg) < 500 || svg[:4] != "<svg" {
		t.Fatalf("invalid SVG output")
	}
}
