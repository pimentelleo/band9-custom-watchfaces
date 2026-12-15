package main

import (
	"bufio"
	"bytes"
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

func TestParseToastXMLAndFriendlyNames(t *testing.T) {
	xml1 := `<toast launch="github-app://notification/open"><visual><binding template="ToastGeneric"><text id="1">Copilot</text><text id="2">Needs your input &amp; review: Implantação AD</text></binding></visual></toast>`
	title, body := ParseToastXML(xml1)
	if title != "Copilot" {
		t.Fatalf("expected title 'Copilot', got %q", title)
	}
	if body != "Needs your input & review: Implantação AD" {
		t.Fatalf("unexpected body: %q", body)
	}

	// Single <text> element -> title empty (caller falls back to appName), text goes to body
	xmlSingle := `<toast><visual><binding template="ToastGeneric"><text>Build concluído ✓</text></binding></visual></toast>`
	t2, b2 := ParseToastXML(xmlSingle)
	if t2 != "" || b2 != "Build concluído ✓" {
		t.Fatalf("unexpected single-text parse: title=%q body=%q", t2, b2)
	}

	// Multi-line <group><subgroup><text>
	xmlMulti := `<toast><visual><binding><text>GitHub</text><group><subgroup><text>PR #42 aprovado</text><text>Checks: 5/5</text></subgroup></group></binding></visual></toast>`
	t3, b3 := ParseToastXML(xmlMulti)
	if t3 != "GitHub" || b3 != "PR #42 aprovado\nChecks: 5/5" {
		t.Fatalf("unexpected multi-text parse: title=%q body=%q", t3, b3)
	}

	if got := ResolveFriendlyAppName("com.github.githubapp", ""); got != "GitHub / Copilot" {
		t.Fatalf("expected 'GitHub / Copilot', got %q", got)
	}
	if got := ResolveFriendlyAppName("MSTeams_8wekyb3d8bbwe!MSTeams", ""); got != "Microsoft Teams" {
		t.Fatalf("expected 'Microsoft Teams', got %q", got)
	}
	if got := ResolveFriendlyAppName("Microsoft.MicrosoftEdge.Stable_8wekyb3d8bbwe!https://web.whatsapp.com/", "WhatsApp Web"); got != "WhatsApp Web" {
		t.Fatalf("expected asset display name override, got %q", got)
	}
	if !IsNoisyInternalHandler("NotifyIconGeneratedAumid_12345") {
		t.Fatal("expected generated AUMID to be marked noisy")
	}
	if IsNoisyInternalHandler("com.github.githubapp") {
		t.Fatal("expected com.github.githubapp not to be noisy")
	}
}

func TestNotificationHubSSEAndLocalAppsGuard(t *testing.T) {
	cfgPath := filepath.Join(t.TempDir(), "config.json")
	cfgStore, err := LoadConfigStore(cfgPath)
	if err != nil {
		t.Fatalf("LoadConfigStore: %v", err)
	}
	pin := cfgStore.Get().Pin
	hub := NewNotificationHub(nil)
	bridge := NewBridgeServer(cfgStore, &fakeAudio{volume: 55}, NewTeamsClient(cfgStore, nil), nil)
	bridge.SetNotificationHub(hub)

	// 1. /local/notify/apps enforces loopback + X-Band9-Local header
	h := bridge.Handler()
	reqNoHdr := httptest.NewRequest(http.MethodGet, "/local/notify/apps", nil)
	reqNoHdr.RemoteAddr = "127.0.0.1:50000"
	recNoHdr := httptest.NewRecorder()
	h.ServeHTTP(recNoHdr, reqNoHdr)
	if recNoHdr.Code != http.StatusForbidden {
		t.Fatalf("expected 403 without X-Band9-Local, got %d", recNoHdr.Code)
	}

	reqLan := httptest.NewRequest(http.MethodPost, "/local/notify/apps", bytes.NewBufferString(`{"allowedApps":["com.github.githubapp"]}`))
	reqLan.RemoteAddr = "192.168.1.99:50000"
	reqLan.Header.Set("X-Band9-Local", "1")
	recLan := httptest.NewRecorder()
	h.ServeHTTP(recLan, reqLan)
	if recLan.Code != http.StatusForbidden {
		t.Fatalf("expected 403 from LAN IP, got %d", recLan.Code)
	}

	// Save allowed apps via localhost + verify persistence on reload
	reqSave := httptest.NewRequest(http.MethodPost, "/local/notify/apps", bytes.NewBufferString(`{"allowedApps":["com.github.githubapp","COM.GITHUB.GITHUBAPP","Microsoft.VisualStudioCode"]}`))
	reqSave.RemoteAddr = "127.0.0.1:50000"
	reqSave.Header.Set("X-Band9-Local", "1")
	recSave := httptest.NewRecorder()
	h.ServeHTTP(recSave, reqSave)
	if recSave.Code != http.StatusOK {
		t.Fatalf("expected 200 saving allowed apps, got %d", recSave.Code)
	}
	if !cfgStore.IsNotifyAppAllowed("com.github.githubapp") || !cfgStore.IsNotifyAppAllowed("microsoft.visualstudiocode") {
		t.Fatalf("expected saved apps to be allowed: %v", cfgStore.GetNotifyAllowedApps())
	}
	if len(cfgStore.GetNotifyAllowedApps()) != 2 {
		t.Fatalf("expected deduped 2 apps, got %v", cfgStore.GetNotifyAllowedApps())
	}
	reloaded, err := LoadConfigStore(cfgPath)
	if err != nil || !reloaded.IsNotifyAppAllowed("com.github.githubapp") {
		t.Fatalf("expected allowed apps persisted to config.json, err=%v", err)
	}

	// 2. /api/events requires valid PIN and streams published notifications over real HTTP SSE
	ts := httptest.NewServer(h)
	defer ts.Close()

	badResp, err := http.Get(ts.URL + "/api/events")
	if err != nil {
		t.Fatalf("GET /api/events unauth: %v", err)
	}
	badResp.Body.Close()
	if badResp.StatusCode != http.StatusUnauthorized {
		t.Fatalf("expected 401 on /api/events without PIN, got %d", badResp.StatusCode)
	}

	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	sseReq, _ := http.NewRequestWithContext(ctx, http.MethodGet, ts.URL+"/api/events", nil)
	sseReq.Header.Set("X-Band9-Token", pin)
	sseResp, err := http.DefaultClient.Do(sseReq)
	if err != nil {
		t.Fatalf("SSE connect failed: %v", err)
	}
	defer sseResp.Body.Close()
	if sseResp.StatusCode != http.StatusOK || !strings.Contains(sseResp.Header.Get("Content-Type"), "text/event-stream") {
		t.Fatalf("unexpected SSE status=%d ct=%q", sseResp.StatusCode, sseResp.Header.Get("Content-Type"))
	}

	// Wait briefly for subscription to register, then publish an event
	deadline := time.Now().Add(2 * time.Second)
	for hub.ClientCount() == 0 && time.Now().Before(deadline) {
		time.Sleep(15 * time.Millisecond)
	}
	if hub.ClientCount() != 1 {
		t.Fatalf("expected 1 SSE client, got %d", hub.ClientCount())
	}

	delivered := hub.Publish(PcNotificationEvent{
		ID:          42,
		AppID:       "com.github.githubapp",
		AppName:     "GitHub / Copilot",
		Title:       "Copilot",
		Body:        "Agent finished",
		TimestampMs: 1734290000000,
	})
	if delivered != 1 {
		t.Fatalf("expected 1 delivery, got %d", delivered)
	}

	sc := bufio.NewScanner(sseResp.Body)
	var gotData string
	for sc.Scan() {
		line := sc.Text()
		if strings.HasPrefix(line, "data: ") {
			gotData = strings.TrimPrefix(line, "data: ")
			break
		}
	}
	if gotData == "" {
		t.Fatal("did not receive SSE data line")
	}
	var decoded PcNotificationEvent
	if err := json.Unmarshal([]byte(gotData), &decoded); err != nil {
		t.Fatalf("unmarshal SSE payload: %v", err)
	}
	if decoded.ID != 42 || decoded.AppID != "com.github.githubapp" || decoded.Body != "Agent finished" {
		t.Fatalf("unexpected decoded SSE event: %+v", decoded)
	}
}
