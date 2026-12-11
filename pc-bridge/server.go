package main

import (
	"crypto/subtle"
	"encoding/json"
	"fmt"
	"html"
	"net"
	"net/http"
	"net/url"
	"os"
	"strconv"
	"strings"
	"time"
)

const discoveryMagic = "BAND9_DISCOVER_V1"

type StatusResponse struct {
	Host            string   `json:"host"`
	Version         string   `json:"version"`
	Mac             string   `json:"mac,omitempty"`
	Macs            []string `json:"macs,omitempty"`
	MicMuted        bool     `json:"micMuted"`
	MicInUse        bool     `json:"micInUse"`
	ActiveApp       string   `json:"activeApp,omitempty"`
	ActiveMicCount  int      `json:"activeMicCount"`
	TotalMicCount   int      `json:"totalMicCount"`
	VolumePercent   int      `json:"volumePercent"`
	TeamsConnected  bool     `json:"teamsConnected"`
	TeamsInMeeting  bool     `json:"teamsInMeeting"`
	TeamsMuted      bool     `json:"teamsMuted"`
	TeamsHandRaised bool     `json:"teamsHandRaised"`
	ActiveSource    string   `json:"activeSource"` // "teams", "active-mic", or "windows"
	EffectiveMuted  bool     `json:"effectiveMuted"`
	Message         string   `json:"message,omitempty"`
}

type BridgeServer struct {
	cfgStore *ConfigStore
	audio    AudioController
	teams    *TeamsClient
	updater  *Updater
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

func (s *BridgeServer) SetUpdater(u *Updater) {
	s.updater = u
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
	macs := getLocalLanMacs()
	primaryMac := ""
	if len(macs) > 0 {
		primaryMac = macs[0]
	}
	return StatusResponse{
		Host:            host,
		Version:         AppVersion,
		Mac:             primaryMac,
		Macs:            macs,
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
	mux.HandleFunc("/local/update/check", s.handleLocalUpdateCheck)
	mux.HandleFunc("/local/update/apply", s.handleLocalUpdateApply)
	mux.HandleFunc("/api/status", s.requireAuth(s.handleStatus))
	mux.HandleFunc("/api/mic/toggle", s.requireAuth(s.handleMicToggle))
	mux.HandleFunc("/api/teams/hand", s.requireAuth(s.handleTeamsHand))
	mux.HandleFunc("/api/volume", s.requireAuth(s.handleVolume))
	mux.HandleFunc("/api/media", s.requireAuth(s.handleMedia))
	return mux
}

func (s *BridgeServer) handleLocalUpdateCheck(w http.ResponseWriter, r *http.Request) {
	if !isLoopbackRemote(r.RemoteAddr) || r.Header.Get("X-Band9-Local") != "1" {
		http.Error(w, "forbidden", http.StatusForbidden)
		return
	}
	if r.Method != http.MethodPost {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return
	}
	if s.updater == nil {
		writeJSON(w, http.StatusOK, UpdateState{Status: "idle", CurrentVersion: AppVersion})
		return
	}
	st, _ := s.updater.CheckNow(true)
	writeJSON(w, http.StatusOK, st)
}

func (s *BridgeServer) handleLocalUpdateApply(w http.ResponseWriter, r *http.Request) {
	if !isLoopbackRemote(r.RemoteAddr) || r.Header.Get("X-Band9-Local") != "1" {
		http.Error(w, "forbidden", http.StatusForbidden)
		return
	}
	if r.Method != http.MethodPost {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return
	}
	if s.updater == nil {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "updater indisponível"})
		return
	}
	go func() {
		_ = s.updater.InstallUpdate()
	}()
	writeJSON(w, http.StatusAccepted, map[string]string{"status": "updating"})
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
	adapters := getLocalLanAdapters()
	primaryIP := "127.0.0.1"
	primaryMac := st.Mac
	if len(adapters) > 0 {
		primaryIP = adapters[0].IP
		if adapters[0].MAC != "" {
			primaryMac = adapters[0].MAC
		}
	}
	ips := getLocalLanIPs()
	q := url.Values{}
	q.Set("h", primaryIP)
	q.Set("p", strconv.Itoa(cfg.Port))
	q.Set("k", normalizePin(cfg.Pin))
	if primaryMac != "" {
		q.Set("m", strings.ReplaceAll(primaryMac, ":", ""))
	}
	q.Set("n", st.Host)
	pairURI := "band9pc://pair?" + q.Encode()
	qrSvg := RenderQRSVG(pairURI, 210)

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

	updateHtml := ""
	if s.updater != nil {
		ust := s.updater.State()
		switch ust.Status {
		case "available":
			updateHtml = fmt.Sprintf(
				`<div class="box" style="border-color:#5CE08C"><div class="lbl" style="color:#5CE08C;font-weight:700">NOVA VERSÃO DISPONÍVEL: v%s</div><div class="row" style="margin-top:8px"><button onclick="fetch('/local/update/apply',{method:'POST',headers:{'X-Band9-Local':'1'}}).then(()=>this.textContent='Baixando e reiniciando...')">Atualizar agora (v%s)</button></div></div>`,
				html.EscapeString(ust.LatestVersion), html.EscapeString(ust.LatestVersion),
			)
		case "downloading", "installing":
			updateHtml = `<div class="box"><div class="lbl" style="color:#E3BC67">Atualização em andamento (verificando SHA-256)...</div></div>`
		case "error":
			updateHtml = fmt.Sprintf(`<div class="box"><div class="lbl" style="color:#F43F5E">Atualização: %s</div></div>`, html.EscapeString(ust.LastError))
		}
	}

	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	_, _ = fmt.Fprintf(w, `<!doctype html>
<html lang="pt-BR"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Band 9 PC Bridge v%s</title>
<style>
body{background:#0A0D10;color:#F0F5F2;font-family:system-ui,-apple-system,Segoe UI,sans-serif;margin:0;padding:24px;display:flex;justify-content:center}
.card{max-width:480px;width:100%%;background:#141A21;border:1px solid #222B36;border-radius:16px;padding:22px}
.kicker{color:#A8D59D;font-size:11px;font-weight:700;letter-spacing:1.4px;text-transform:uppercase}
h1{margin:4px 0 14px;font-size:20px}
.box{background:#0C1015;border:1px solid #222B36;border-radius:12px;padding:14px;margin:10px 0}
.qr{display:flex;flex-direction:column;align-items:center;text-align:center;gap:10px}
.qr svg{border-radius:12px;box-shadow:0 4px 18px rgba(0,0,0,.45)}
.lbl{color:#94A3B4;font-size:12px}.val{font-family:ui-monospace,Consolas,monospace;font-size:18px;font-weight:700;color:#E3BC67;margin-top:4px}
.row{display:flex;gap:8px;margin-top:12px;flex-wrap:wrap}
button{background:#1F2B24;color:#A8D59D;border:1px solid #32453A;border-radius:10px;padding:10px 14px;font-weight:600;cursor:pointer}
button:hover{background:#283A2F}
.pill{display:inline-block;padding:4px 10px;border-radius:999px;font-size:12px;font-weight:700;background:#1A222B;color:%s}
</style></head><body><div class="card">
<div class="kicker">BAND 9 COMPANION · WINDOWS BRIDGE v%s</div>
<h1>%s</h1>
%s
<div class="box qr">
%s
<div class="lbl">Abra <b>Band 9 Companion → Recursos → Controle do PC → Escanear QR</b><br>Configura IP, PIN e MAC automaticamente (reconecta mesmo se o IP mudar!).</div>
</div>
<div class="box"><div class="lbl">Rede local · MAC %s</div><div class="val">%s:%d · PIN %s</div><div class="lbl" style="margin-top:4px">IPs: %s</div></div>
<div class="box"><div class="lbl">Estado atual</div>
<div style="margin-top:6px"><span class="pill">%s</span> · Volume Windows: <b>%d%%</b></div>
<div class="lbl" style="margin-top:8px">%s</div></div>
<div class="row">
<button onclick="fetch('/api/mic/toggle?token=%s',{method:'POST'}).then(()=>location.reload())">Alternar Mute Mic</button>
<button onclick="fetch('/api/media?action=play_pause&token=%s',{method:'POST'})">Play/Pause Mídia PC</button>
<button onclick="navigator.clipboard.writeText('%s')">Copiar Link</button>
<button onclick="fetch('/local/update/check',{method:'POST',headers:{'X-Band9-Local':'1'}}).then(()=>location.reload())">Verificar atualizações</button>
</div>
</div></body></html>`,
		html.EscapeString(AppVersion),
		micColor,
		html.EscapeString(AppVersion),
		html.EscapeString(st.Host),
		updateHtml,
		qrSvg,
		html.EscapeString(primaryMac),
		html.EscapeString(primaryIP), cfg.Port, html.EscapeString(cfg.Pin),
		html.EscapeString(strings.Join(ips, ", ")),
		micBadge, st.VolumePercent,
		html.EscapeString(teamsBadge),
		html.EscapeString(cfg.Pin),
		html.EscapeString(cfg.Pin),
		html.EscapeString(pairURI),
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
			macs := getLocalLanMacs()
			primaryMac := ""
			if len(macs) > 0 {
				primaryMac = macs[0]
			}
			reply, _ := json.Marshal(map[string]any{
				"magic":   "BAND9_PC_BRIDGE",
				"host":    host,
				"port":    cfgStore.Get().Port,
				"version": AppVersion,
				"mac":     primaryMac,
				"macs":    macs,
			})
			_, _ = conn.WriteToUDP(reply, remote)
		}
	}()
	return conn, nil
}
