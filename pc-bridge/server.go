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
	cfgStore      *ConfigStore
	audio         AudioController
	teams         *TeamsClient
	notifyHub     *NotificationHub
	notifyWatcher *WindowsNotificationWatcher
	onUpdate      func()
}

func NewBridgeServer(cfgStore *ConfigStore, audio AudioController, teams *TeamsClient, onUpdate func()) *BridgeServer {
	return &BridgeServer{
		cfgStore: cfgStore,
		audio:    audio,
		teams:    teams,
		onUpdate: onUpdate,
	}
}

func (s *BridgeServer) SetNotificationHub(h *NotificationHub) {
	s.notifyHub = h
}

func (s *BridgeServer) SetNotificationWatcher(w *WindowsNotificationWatcher) {
	s.notifyWatcher = w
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
	mux.HandleFunc("/local/notify/apps", s.handleLocalNotifyApps)
	mux.HandleFunc("/local/notify/request-access", s.handleLocalNotifyRequestAccess)
	mux.HandleFunc("/local/notify/open-settings", s.handleLocalOpenNotifySettings)
	mux.HandleFunc("/local/notify/test", s.handleLocalNotifyTest)
	mux.HandleFunc("/api/status", s.requireAuth(s.handleStatus))
	mux.HandleFunc("/api/events", s.requireAuth(s.handleEvents))
	mux.HandleFunc("/api/mic/toggle", s.requireAuth(s.handleMicToggle))
	mux.HandleFunc("/api/teams/hand", s.requireAuth(s.handleTeamsHand))
	mux.HandleFunc("/api/volume", s.requireAuth(s.handleVolume))
	mux.HandleFunc("/api/media", s.requireAuth(s.handleMedia))
	return mux
}

func (s *BridgeServer) handleLocalNotifyRequestAccess(w http.ResponseWriter, r *http.Request) {
	if !isLoopbackRemote(r.RemoteAddr) || r.Header.Get("X-Band9-Local") != "1" {
		http.Error(w, "forbidden", http.StatusForbidden)
		return
	}
	if r.Method != http.MethodPost {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return
	}
	status := GetNotificationAccessStatus()
	var err error
	if s.notifyWatcher != nil {
		status, err = s.notifyWatcher.RevalidateAccess()
	} else {
		status, err = RequestNotificationAccess()
	}
	resp := map[string]any{"accessStatus": status}
	if err != nil {
		resp["error"] = err.Error()
	}
	writeJSON(w, http.StatusOK, resp)
}

func (s *BridgeServer) handleLocalOpenNotifySettings(w http.ResponseWriter, r *http.Request) {
	if !isLoopbackRemote(r.RemoteAddr) || r.Header.Get("X-Band9-Local") != "1" {
		http.Error(w, "forbidden", http.StatusForbidden)
		return
	}
	if r.Method != http.MethodPost {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return
	}
	OpenWindowsNotificationSettings()
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}

func (s *BridgeServer) handleEvents(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return
	}
	if s.notifyHub == nil {
		http.Error(w, "notifications unavailable", http.StatusServiceUnavailable)
		return
	}
	flusher, ok := w.(http.Flusher)
	if !ok {
		http.Error(w, "streaming unsupported", http.StatusInternalServerError)
		return
	}

	w.Header().Set("Content-Type", "text/event-stream; charset=utf-8")
	w.Header().Set("Cache-Control", "no-cache")
	w.Header().Set("Connection", "keep-alive")
	w.WriteHeader(http.StatusOK)
	_, _ = fmt.Fprint(w, ": connected\n\n")
	flusher.Flush()

	ch, cancel := s.notifyHub.Subscribe()
	defer cancel()

	ticker := time.NewTicker(45 * time.Second)
	defer ticker.Stop()

	ctx := r.Context()
	for {
		select {
		case <-ctx.Done():
			return
		case evt, open := <-ch:
			if !open {
				return
			}
			b, err := json.Marshal(evt)
			if err != nil {
				continue
			}
			if _, err := fmt.Fprintf(w, "event: notification\ndata: %s\n\n", b); err != nil {
				return
			}
			flusher.Flush()
		case <-ticker.C:
			if _, err := fmt.Fprint(w, ": ping\n\n"); err != nil {
				return
			}
			flusher.Flush()
		}
	}
}

func (s *BridgeServer) handleLocalNotifyApps(w http.ResponseWriter, r *http.Request) {
	if !isLoopbackRemote(r.RemoteAddr) || r.Header.Get("X-Band9-Local") != "1" {
		http.Error(w, "forbidden", http.StatusForbidden)
		return
	}
	switch r.Method {
	case http.MethodGet:
		apps, _ := ListWindowsNotifyApps(s.cfgStore)
		clients := 0
		if s.notifyHub != nil {
			clients = s.notifyHub.ClientCount()
		}
		writeJSON(w, http.StatusOK, map[string]any{
			"apps":             apps,
			"allowedApps":      s.cfgStore.GetNotifyAllowedApps(),
			"connectedClients": clients,
			"accessStatus":     GetNotificationAccessStatus(),
			"packagedMsix":     IsPackagedMSIX(),
		})
	case http.MethodPost:
		var body struct {
			AllowedApps []string `json:"allowedApps"`
		}
		if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 256*1024)).Decode(&body); err != nil {
			writeJSON(w, http.StatusBadRequest, map[string]string{"error": "JSON inválido"})
			return
		}
		saved := s.cfgStore.SetNotifyAllowedApps(body.AllowedApps)
		if s.onUpdate != nil {
			s.onUpdate()
		}
		writeJSON(w, http.StatusOK, map[string]any{"allowedApps": saved})
	default:
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
	}
}

func (s *BridgeServer) handleLocalNotifyTest(w http.ResponseWriter, r *http.Request) {
	if !isLoopbackRemote(r.RemoteAddr) || r.Header.Get("X-Band9-Local") != "1" {
		http.Error(w, "forbidden", http.StatusForbidden)
		return
	}
	if r.Method != http.MethodPost {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return
	}
	if s.notifyHub == nil {
		writeJSON(w, http.StatusServiceUnavailable, map[string]string{"error": "hub indisponível"})
		return
	}
	host, _ := os.Hostname()
	if host == "" {
		host = "Windows PC"
	}
	delivered := s.notifyHub.Publish(PcNotificationEvent{
		Action:      "add",
		ID:          time.Now().UnixMilli(),
		AppID:       "com.github.githubapp",
		AppName:     "GitHub / Copilot",
		Title:       "Teste do PC (" + host + ")",
		Body:        "Notificações oficiais do Windows → Band 9 funcionando!",
		TimestampMs: time.Now().UnixMilli(),
	})
	writeJSON(w, http.StatusOK, map[string]any{"delivered": delivered})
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

	accessStatus := GetNotificationAccessStatus()
	accessBanner := ""
	switch accessStatus {
	case "allowed":
		accessBanner = `<div class="lbl" style="color:#5CE08C;margin-top:4px">API oficial do Windows (UserNotificationListener) ativa ✓ · remover no PC também remove da pulseira.</div>`
	case "denied":
		accessBanner = `<div class="box" style="border-color:#F43F5E;margin:8px 0 4px"><div class="lbl" style="color:#F43F5E;font-weight:700">Permissão de notificações negada no Windows</div><div class="row" style="margin-top:8px"><button onclick="fetch('/local/notify/open-settings',{method:'POST',headers:{'X-Band9-Local':'1'}})">Abrir Privacidade → Notificações</button><button onclick="fetch('/local/notify/request-access',{method:'POST',headers:{'X-Band9-Local':'1'}}).then(()=>location.reload())">Verificar novamente</button></div></div>`
	case "unspecified":
		accessBanner = `<div class="box" style="border-color:#E3BC67;margin:8px 0 4px"><div class="lbl" style="color:#E3BC67;font-weight:700">Conceda permissão para ler notificações do Windows</div><div class="row" style="margin-top:8px"><button onclick="fetch('/local/notify/request-access',{method:'POST',headers:{'X-Band9-Local':'1'}}).then(()=>location.reload())">Autorizar notificações agora</button></div></div>`
	default:
		accessBanner = `<div class="box" style="border-color:#E3BC67;margin:8px 0 4px"><div class="lbl" style="color:#E3BC67">Execute via pacote <b>MSIX</b> (Microsoft Store ou <code>register-local.ps1</code>) para habilitar a API oficial <code>UserNotificationListener</code> e o <code>StartupTask</code>.</div></div>`
	}

	notifyClients := 0
	if s.notifyHub != nil {
		notifyClients = s.notifyHub.ClientCount()
	}
	notifyPillText := "Aguardando celular (Wi-Fi)"
	notifyPillColor := "#94A3B4"
	if notifyClients > 0 {
		notifyPillText = "Celular conectado ✓"
		notifyPillColor = "#5CE08C"
	}

	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	_, _ = fmt.Fprintf(w, `<!doctype html>
<html lang="pt-BR"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Band 9 PC Bridge v%s</title>
<style>
body{background:#0A0D10;color:#F0F5F2;font-family:system-ui,-apple-system,Segoe UI,sans-serif;margin:0;padding:24px;display:flex;justify-content:center}
.card{max-width:520px;width:100%%;background:#141A21;border:1px solid #222B36;border-radius:16px;padding:22px}
.kicker{color:#A8D59D;font-size:11px;font-weight:700;letter-spacing:1.4px;text-transform:uppercase}
h1{margin:4px 0 14px;font-size:20px}
.box{background:#0C1015;border:1px solid #222B36;border-radius:12px;padding:14px;margin:10px 0}
.qr{display:flex;flex-direction:column;align-items:center;text-align:center;gap:10px}
.qr svg{border-radius:12px;box-shadow:0 4px 18px rgba(0,0,0,.45)}
.lbl{color:#94A3B4;font-size:12px}.val{font-family:ui-monospace,Consolas,monospace;font-size:18px;font-weight:700;color:#E3BC67;margin-top:4px}
.row{display:flex;gap:8px;margin-top:12px;flex-wrap:wrap;align-items:center}
button{background:#1F2B24;color:#A8D59D;border:1px solid #32453A;border-radius:10px;padding:10px 14px;font-weight:600;cursor:pointer}
button:hover{background:#283A2F}
.pill{display:inline-block;padding:4px 10px;border-radius:999px;font-size:12px;font-weight:700;background:#1A222B;color:%s}
.pill-n{display:inline-block;padding:3px 9px;border-radius:999px;font-size:11.5px;font-weight:700;background:#1A222B;color:%s}
.search{width:100%%;box-sizing:border-box;background:#141A21;color:#F0F5F2;border:1px solid #26313E;border-radius:8px;padding:8px 10px;font-size:13px;margin-top:8px}
.app-list{max-height:240px;overflow-y:auto;margin-top:8px;border:1px solid #1C242E;border-radius:8px;padding:4px}
.app-row{display:flex;align-items:center;gap:10px;padding:7px 8px;border-radius:6px;cursor:pointer}
.app-row:hover{background:#161E27}
.app-row input{accent-color:#5CE08C;width:16px;height:16px;flex-shrink:0}
.app-meta{min-width:0;flex:1}
.app-name{font-size:13px;font-weight:600;color:#F0F5F2;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.app-id{font-size:11px;color:#7B8A9B;font-family:ui-monospace,Consolas,monospace;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.app-cnt{font-size:11px;color:#A8D59D;background:#1A2520;padding:2px 7px;border-radius:999px;flex-shrink:0}
</style></head><body><div class="card">
<div class="kicker">BAND 9 COMPANION · WINDOWS MSIX BRIDGE v%s</div>
<h1>%s</h1>
<div class="box qr">
%s
<div class="lbl">Abra <b>Band 9 Companion → Recursos → Controle do PC → Escanear QR</b><br>Configura IP, PIN e MAC automaticamente (reconecta mesmo se o IP mudar!).</div>
</div>
<div class="box"><div class="lbl">Rede local · MAC %s</div><div class="val">%s:%d · PIN %s</div><div class="lbl" style="margin-top:4px">IPs: %s</div></div>
<div class="box"><div class="lbl">Estado atual</div>
<div style="margin-top:6px"><span class="pill">%s</span> · Volume Windows: <b>%d%%</b></div>
<div class="lbl" style="margin-top:8px">%s</div></div>
<div class="box">
<div style="display:flex;justify-content:space-between;align-items:center;gap:8px;flex-wrap:wrap">
<div style="font-weight:700;font-size:14px">Notificações do Windows → Band 9</div>
<span id="notifyConnPill" class="pill-n">%s</span>
</div>
%s
<div id="notifySummary" class="lbl" style="margin-top:4px">Escolha abaixo quais aplicativos do PC devem enviar notificações para a pulseira.</div>
<input id="appSearch" class="search" type="search" placeholder="Filtrar apps (ex.: GitHub, Copilot, Outlook, Teams...)">
<div class="row" style="margin-top:8px;justify-content:space-between">
<div class="lbl">Apps aparecem automaticamente assim que notificarem no Windows.</div>
<button id="btnTestNotify" style="padding:6px 11px;font-size:12px">Testar na pulseira</button>
</div>
<div id="appList" class="app-list"><div class="lbl" style="padding:10px">Carregando aplicativos...</div></div>
</div>
<div class="row">
<button onclick="fetch('/api/mic/toggle?token=%s',{method:'POST'}).then(()=>location.reload())">Alternar Mute Mic</button>
<button onclick="fetch('/api/media?action=play_pause&token=%s',{method:'POST'})">Play/Pause Mídia PC</button>
<button onclick="navigator.clipboard.writeText('%s')">Copiar Link</button>
<button onclick="location.reload()">Atualizar</button>
</div>
</div>
<script>
(function(){
  const hdr = {'X-Band9-Local':'1','Content-Type':'application/json'};
  let allApps = [];
  let selected = new Set();
  const listEl = document.getElementById('appList');
  const searchEl = document.getElementById('appSearch');
  const sumEl = document.getElementById('notifySummary');
  const pillEl = document.getElementById('notifyConnPill');
  const testBtn = document.getElementById('btnTestNotify');

  function updateSummary(){
    const n = selected.size;
    sumEl.textContent = n === 0
      ? 'Nenhum app marcado — selecione os aplicativos do Windows que deseja receber na Band 9.'
      : n + ' aplicativo(s) do Windows encaminhando notificações para a Band 9.';
  }

  function render(){
    const q = (searchEl.value || '').trim().toLowerCase();
    const filtered = allApps.filter(a => {
      if (!q) return true;
      return (a.displayName || '').toLowerCase().includes(q) || (a.id || '').toLowerCase().includes(q);
    });
    listEl.textContent = '';
    if (filtered.length === 0){
      const empty = document.createElement('div');
      empty.className = 'lbl';
      empty.style.padding = '10px';
      empty.textContent = 'Nenhum aplicativo encontrado.';
      listEl.appendChild(empty);
      return;
    }
    const selOrig = new Map();
    for (const a of allApps){ if (selected.has(a.id.toLowerCase())) selOrig.set(a.id.toLowerCase(), a.id); }
    for (const a of filtered){
      const row = document.createElement('label');
      row.className = 'app-row';
      const cb = document.createElement('input');
      cb.type = 'checkbox';
      cb.checked = selected.has(a.id.toLowerCase());
      cb.addEventListener('change', () => {
        if (cb.checked){ selected.add(a.id.toLowerCase()); selOrig.set(a.id.toLowerCase(), a.id); }
        else { selected.delete(a.id.toLowerCase()); selOrig.delete(a.id.toLowerCase()); }
        const arr = Array.from(selOrig.values());
        updateSummary();
        fetch('/local/notify/apps', {method:'POST', headers:hdr, body:JSON.stringify({allowedApps:arr})});
      });
      const meta = document.createElement('div');
      meta.className = 'app-meta';
      const nm = document.createElement('div');
      nm.className = 'app-name';
      nm.textContent = a.displayName || a.id;
      const idEl = document.createElement('div');
      idEl.className = 'app-id';
      idEl.textContent = a.id;
      meta.appendChild(nm);
      meta.appendChild(idEl);
      row.appendChild(cb);
      row.appendChild(meta);
      if (a.toastCount > 0){
        const cnt = document.createElement('span');
        cnt.className = 'app-cnt';
        cnt.textContent = a.toastCount + (a.toastCount === 1 ? ' aviso' : ' avisos');
        row.appendChild(cnt);
      }
      listEl.appendChild(row);
    }
  }

  searchEl.addEventListener('input', render);
  testBtn.addEventListener('click', () => {
    testBtn.disabled = true;
    fetch('/local/notify/test', {method:'POST', headers:hdr})
      .then(r => r.json())
      .then(d => {
        testBtn.textContent = d.delivered > 0 ? 'Enviado ✓' : 'Celular desconectado';
        setTimeout(() => { testBtn.textContent = 'Testar na pulseira'; testBtn.disabled = false; }, 2200);
      })
      .catch(() => { testBtn.textContent = 'Erro'; testBtn.disabled = false; });
  });

  fetch('/local/notify/apps', {headers:{'X-Band9-Local':'1'}})
    .then(r => r.json())
    .then(d => {
      allApps = d.apps || [];
      selected = new Set((d.allowedApps || []).map(x => x.toLowerCase()));
      if (d.connectedClients > 0){
        pillEl.textContent = 'Celular conectado ✓';
        pillEl.style.color = '#5CE08C';
      }
      updateSummary();
      render();
    })
    .catch(() => {
      listEl.textContent = 'Não foi possível carregar os aplicativos do Windows.';
    });
})();
</script>
</body></html>`,
		html.EscapeString(AppVersion),
		micColor,
		notifyPillColor,
		html.EscapeString(AppVersion),
		html.EscapeString(st.Host),
		qrSvg,
		html.EscapeString(primaryMac),
		html.EscapeString(primaryIP), cfg.Port, html.EscapeString(cfg.Pin),
		html.EscapeString(strings.Join(ips, ", ")),
		micBadge, st.VolumePercent,
		html.EscapeString(teamsBadge),
		notifyPillText,
		accessBanner,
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
