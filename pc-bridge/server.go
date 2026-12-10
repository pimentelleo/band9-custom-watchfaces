package main

import (
	"crypto/subtle"
	"encoding/json"
	"fmt"
	"html"
	"net"
	"net/http"
	"os"
	"strconv"
	"strings"
	"time"
)

const discoveryMagic = "BAND9_DISCOVER_V1"

type StatusResponse struct {
	Host            string `json:"host"`
	Version         string `json:"version"`
	MicMuted        bool   `json:"micMuted"`
	MicInUse        bool   `json:"micInUse"`
	ActiveApp       string `json:"activeApp,omitempty"`
	ActiveMicCount  int    `json:"activeMicCount"`
	TotalMicCount   int    `json:"totalMicCount"`
	VolumePercent   int    `json:"volumePercent"`
	TeamsConnected  bool   `json:"teamsConnected"`
	TeamsInMeeting  bool   `json:"teamsInMeeting"`
	TeamsMuted      bool   `json:"teamsMuted"`
	TeamsHandRaised bool   `json:"teamsHandRaised"`
	ActiveSource    string `json:"activeSource"` // "teams", "active-mic", or "windows"
	EffectiveMuted  bool   `json:"effectiveMuted"`
	Message         string `json:"message,omitempty"`
}

type BridgeServer struct {
	cfgStore *ConfigStore
	audio    AudioController
	teams    *TeamsClient
	onUpdate func()
}

func NewBridgeServer(cfgStore *ConfigStore, audio AudioController, teams *TeamsClient, onUpdate func()) *BridgeServer {
	return &BridgeServer{
		cfgStore: cfgStore,
		audio:    audio,
		teams:    teams,
		onUpdate: onUpdate,
	}
}

func (s *BridgeServer) BuildStatus(msg string) StatusResponse {
	host, _ := os.Hostname()
	if host == "" {
		host = "Windows-PC"
	}
	micSnap, _ := s.audio.InspectMics()
	vol, _ := s.audio.GetMasterVolume()
	ts := s.teams.State()

	source := "windows"
	effMuted := micSnap.Muted
	if ts.InMeeting && ts.CanToggleMute {
		source = "teams"
		effMuted = ts.IsMuted || micSnap.Muted
	} else if micSnap.InUse {
		source = "active-mic"
	}
	return StatusResponse{
		Host:            host,
		Version:         AppVersion,
		MicMuted:        micSnap.Muted,
		MicInUse:        micSnap.InUse,
		ActiveApp:       micSnap.ActiveApp,
		ActiveMicCount:  micSnap.ActiveMicCount,
		TotalMicCount:   micSnap.TotalMicCount,
		VolumePercent:   vol,
		TeamsConnected:  ts.Connected,
		TeamsInMeeting:  ts.InMeeting,
		TeamsMuted:      ts.IsMuted,
		TeamsHandRaised: ts.IsHandRaised,
		ActiveSource:    source,
		EffectiveMuted:  effMuted,
		Message:         msg,
	}
}

func (s *BridgeServer) Handler() http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("/", s.handleDashboard)
	mux.HandleFunc("/api/status", s.requireAuth(s.handleStatus))
	mux.HandleFunc("/api/mic/toggle", s.requireAuth(s.handleMicToggle))
	mux.HandleFunc("/api/teams/hand", s.requireAuth(s.handleTeamsHand))
	mux.HandleFunc("/api/volume", s.requireAuth(s.handleVolume))
	mux.HandleFunc("/api/media", s.requireAuth(s.handleMedia))
	return mux
}

func (s *BridgeServer) requireAuth(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		expected := normalizePin(s.cfgStore.Get().Pin)
		got := normalizePin(r.Header.Get("X-Band9-Token"))
		if got == "" {
			got = normalizePin(r.URL.Query().Get("token"))
		}
		if len(got) != len(expected) || subtle.ConstantTimeCompare([]byte(got), []byte(expected)) != 1 {
			writeJSON(w, http.StatusUnauthorized, map[string]string{"error": "PIN inválido"})
			return
		}
		next(w, r)
	}
}

func (s *BridgeServer) handleStatus(w http.ResponseWriter, _ *http.Request) {
	writeJSON(w, http.StatusOK, s.BuildStatus("ok"))
}

func (s *BridgeServer) handleMicToggle(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost && r.Method != http.MethodGet {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return
	}
	ts := s.teams.State()
	msg := ""
	if ts.InMeeting && ts.CanToggleMute {
		if err := s.teams.ToggleMute(); err == nil {
			// Give Teams ~120ms to push updated meetingState back over local WS
			time.Sleep(120 * time.Millisecond)
			msg = "Teams mute alternado"
		} else {
			_, _ = s.audio.ToggleMicMuted()
			msg = "Mic Windows alternado (fallback)"
		}
	} else {
		muted, err := s.audio.ToggleMicMuted()
		if err != nil {
			writeJSON(w, http.StatusInternalServerError, map[string]string{"error": err.Error()})
			return
		}
		if muted {
			msg = "Microfone Windows mutado"
		} else {
			msg = "Microfone Windows ativo"
		}
	}
	if s.onUpdate != nil {
		s.onUpdate()
	}
	writeJSON(w, http.StatusOK, s.BuildStatus(msg))
}

func (s *BridgeServer) handleTeamsHand(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost && r.Method != http.MethodGet {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return
	}
	ts := s.teams.State()
	if ts.InMeeting && ts.CanToggleHand {
		if err := s.teams.ToggleHand(); err == nil {
			time.Sleep(120 * time.Millisecond)
			writeJSON(w, http.StatusOK, s.BuildStatus("Mão alternada no Teams"))
			return
		}
	}
	writeJSON(w, http.StatusOK, s.BuildStatus("Teams fora de reunião"))
}

func (s *BridgeServer) handleVolume(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost && r.Method != http.MethodGet {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return
	}
	pctStr := r.URL.Query().Get("percent")
	deltaStr := r.URL.Query().Get("delta")
	if pctStr != "" {
		if pct, err := strconv.Atoi(pctStr); err == nil {
			if err := s.audio.SetMasterVolume(pct); err != nil {
				writeJSON(w, http.StatusInternalServerError, map[string]string{"error": err.Error()})
				return
			}
		}
	} else if deltaStr != "" {
		if d, err := strconv.Atoi(deltaStr); err == nil {
			cur, _ := s.audio.GetMasterVolume()
			_ = s.audio.SetMasterVolume(cur + d)
		}
	}
	writeJSON(w, http.StatusOK, s.BuildStatus("Volume ajustado"))
}

func (s *BridgeServer) handleMedia(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost && r.Method != http.MethodGet {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return
	}
	action := strings.ToLower(strings.TrimSpace(r.URL.Query().Get("action")))
	if err := s.audio.SendMediaKey(action); err != nil {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": err.Error()})
		return
	}
	writeJSON(w, http.StatusOK, s.BuildStatus("Mídia PC: "+action))
}

func isLoopbackRemote(remoteAddr string) bool {
	host, _, err := net.SplitHostPort(remoteAddr)
	if err != nil {
		host = remoteAddr
	}
	ip := net.ParseIP(host)
	return ip != nil && ip.IsLoopback()
}

func (s *BridgeServer) handleDashboard(w http.ResponseWriter, r *http.Request) {
	if r.URL.Path != "/" {
		http.NotFound(w, r)
		return
	}
	// Security: ONLY show the PIN dashboard to localhost (the PC user themselves)!
	if !isLoopbackRemote(r.RemoteAddr) {
		http.Error(w, "Painel local disponível apenas em http://127.0.0.1", http.StatusForbidden)
		return
	}
	cfg := s.cfgStore.Get()
	st := s.BuildStatus("")
	ips := getLocalLanIPs()
	primaryIP := "127.0.0.1"
	if len(ips) > 0 {
		primaryIP = ips[0]
	}
	teamsBadge := fmt.Sprintf("Microfones: %d conectados · %d em uso agora", st.TotalMicCount, st.ActiveMicCount)
	if st.ActiveApp != "" {
		teamsBadge += fmt.Sprintf(" (%s)", st.ActiveApp)
	}
	if st.TeamsConnected {
		if st.TeamsInMeeting {
			teamsBadge += " · Teams API ✓"
		}
	}
	micBadge := "MIC ATIVO"
	micColor := "#5CE08C"
	if st.EffectiveMuted {
		micBadge = "MIC MUTADO"
		micColor = "#F43F5E"
	}

	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	_, _ = fmt.Fprintf(w, `<!doctype html>
<html lang="pt-BR"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Band 9 PC Bridge v%s</title>
<style>
body{background:#0A0D10;color:#F0F5F2;font-family:system-ui,-apple-system,Segoe UI,sans-serif;margin:0;padding:24px;display:flex;justify-content:center}
.card{max-width:460px;width:100%%;background:#141A21;border:1px solid #222B36;border-radius:16px;padding:22px}
.kicker{color:#A8D59D;font-size:11px;font-weight:700;letter-spacing:1.4px;text-transform:uppercase}
h1{margin:4px 0 14px;font-size:20px}
.box{background:#0C1015;border:1px solid #222B36;border-radius:12px;padding:14px;margin:10px 0}
.lbl{color:#94A3B4;font-size:12px}.val{font-family:ui-monospace,Consolas,monospace;font-size:20px;font-weight:700;color:#E3BC67;margin-top:4px}
.row{display:flex;gap:8px;margin-top:12px;flex-wrap:wrap}
button{background:#1F2B24;color:#A8D59D;border:1px solid #32453A;border-radius:10px;padding:10px 14px;font-weight:600;cursor:pointer}
button:hover{background:#283A2F}
.pill{display:inline-block;padding:4px 10px;border-radius:999px;font-size:12px;font-weight:700;background:#1A222B;color:%s}
</style></head><body><div class="card">
<div class="kicker">BAND 9 COMPANION · WINDOWS BRIDGE v%s</div>
<h1>%s</h1>
<div class="box"><div class="lbl">IP na rede local (Wi-Fi)</div><div class="val">%s:%d</div><div class="lbl" style="margin-top:4px">Todos os IPs: %s</div></div>
<div class="box"><div class="lbl">PIN de Pareamento (coloque no app Android)</div><div class="val">%s</div></div>
<div class="box"><div class="lbl">Estado atual</div>
<div style="margin-top:6px"><span class="pill">%s</span> · Volume Windows: <b>%d%%</b></div>
<div class="lbl" style="margin-top:8px">Teams API: %s</div></div>
<div class="row">
<button onclick="fetch('/api/mic/toggle?token=%s',{method:'POST'}).then(()=>location.reload())">Alternar Mute Mic</button>
<button onclick="fetch('/api/media?action=play_pause&token=%s',{method:'POST'})">Play/Pause Mídia PC</button>
<button onclick="location.reload()">Atualizar</button>
</div>
<p class="lbl" style="margin-top:14px">No Band 9 Companion (aba Recursos → Controle do PC), toque em <b>Buscar PC na rede</b> e digite este PIN.</p>
</div></body></html>`,
		html.EscapeString(AppVersion),
		micColor,
		html.EscapeString(AppVersion),
		html.EscapeString(st.Host),
		html.EscapeString(primaryIP), cfg.Port,
		html.EscapeString(strings.Join(ips, ", ")),
		html.EscapeString(cfg.Pin),
		micBadge, st.VolumePercent,
		html.EscapeString(teamsBadge),
		html.EscapeString(cfg.Pin),
		html.EscapeString(cfg.Pin),
	)
}

func writeJSON(w http.ResponseWriter, code int, v any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(code)
	_ = json.NewEncoder(w).Encode(v)
}

// StartDiscoveryResponder listens on UDP :8943 and replies to BAND9_DISCOVER_V1 broadcasts
// with hostname + HTTP port (never leaking the pairing PIN!).
func StartDiscoveryResponder(cfgStore *ConfigStore) (*net.UDPConn, error) {
	addr := &net.UDPAddr{IP: net.IPv4zero, Port: DiscoveryPort}
	conn, err := net.ListenUDP("udp4", addr)
	if err != nil {
		return nil, err
	}
	go func() {
		buf := make([]byte, 256)
		for {
			n, remote, err := conn.ReadFromUDP(buf)
			if err != nil {
				return
			}
			if strings.TrimSpace(string(buf[:n])) != discoveryMagic {
				continue
			}
			host, _ := os.Hostname()
			reply, _ := json.Marshal(map[string]any{
				"magic":   "BAND9_PC_BRIDGE",
				"host":    host,
				"port":    cfgStore.Get().Port,
				"version": AppVersion,
			})
			_, _ = conn.WriteToUDP(reply, remote)
		}
	}()
	return conn, nil
}
