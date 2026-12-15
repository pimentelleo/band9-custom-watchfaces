package main

import (
	"encoding/xml"
	"io"
	"path/filepath"
	"strings"
	"sync"
)

type PcNotificationEvent struct {
	Action      string `json:"action,omitempty"` // "add" (default) or "remove"
	ID          int64  `json:"id"`
	AppID       string `json:"appId"`
	AppName     string `json:"appName"`
	Title       string `json:"title,omitempty"`
	Body        string `json:"body,omitempty"`
	TimestampMs int64  `json:"timestampMs,omitempty"`
}

type WindowsNotifyApp struct {
	ID          string `json:"id"`
	DisplayName string `json:"displayName"`
	ToastCount  int    `json:"toastCount"`
	Featured    bool   `json:"featured"`
	Allowed     bool   `json:"allowed"`
}

// NotificationHub fans out allowed Windows notifications to connected Android SSE clients.
type NotificationHub struct {
	mu      sync.Mutex
	nextID  int
	clients map[int]chan PcNotificationEvent
	onCount func(int)
}

func NewNotificationHub(onCount func(int)) *NotificationHub {
	return &NotificationHub{
		clients: make(map[int]chan PcNotificationEvent),
		onCount: onCount,
	}
}

func (h *NotificationHub) Subscribe() (<-chan PcNotificationEvent, func()) {
	ch := make(chan PcNotificationEvent, 32)
	h.mu.Lock()
	h.nextID++
	id := h.nextID
	h.clients[id] = ch
	cnt := len(h.clients)
	cb := h.onCount
	h.mu.Unlock()

	if cb != nil {
		cb(cnt)
	}

	var once sync.Once
	cancel := func() {
		once.Do(func() {
			h.mu.Lock()
			delete(h.clients, id)
			close(ch)
			rem := len(h.clients)
			cb2 := h.onCount
			h.mu.Unlock()
			if cb2 != nil {
				cb2(rem)
			}
		})
	}
	return ch, cancel
}

func (h *NotificationHub) Publish(evt PcNotificationEvent) int {
	h.mu.Lock()
	defer h.mu.Unlock()
	delivered := 0
	for _, ch := range h.clients {
		select {
		case ch <- evt:
			delivered++
		default:
			// Slow consumer: drop oldest buffered event to keep the latest notification fresh
			select {
			case <-ch:
			default:
			}
			select {
			case ch <- evt:
				delivered++
			default:
			}
		}
	}
	return delivered
}

func (h *NotificationHub) ClientCount() int {
	h.mu.Lock()
	defer h.mu.Unlock()
	return len(h.clients)
}

// ParseToastXML extracts title and body text from a Windows Toast XML payload.
// Handles nested <visual><binding><text> / <group><subgroup><text> and XML entities.
func ParseToastXML(raw string) (title string, body string) {
	raw = strings.TrimSpace(raw)
	if raw == "" {
		return "", ""
	}
	dec := xml.NewDecoder(strings.NewReader(raw))
	dec.Strict = false
	var texts []string
	var inText bool
	var cur strings.Builder

	for {
		tok, err := dec.Token()
		if err != nil {
			if err != io.EOF && len(texts) == 0 {
				break
			}
			break
		}
		switch t := tok.(type) {
		case xml.StartElement:
			if strings.EqualFold(t.Name.Local, "text") {
				inText = true
				cur.Reset()
			}
		case xml.CharData:
			if inText {
				cur.Write(t)
			}
		case xml.EndElement:
			if inText && strings.EqualFold(t.Name.Local, "text") {
				inText = false
				line := normalizeNotificationLine(cur.String())
				if line != "" {
					texts = append(texts, line)
				}
			}
		}
	}

	switch len(texts) {
	case 0:
		return "", ""
	case 1:
		return "", texts[0]
	default:
		return texts[0], strings.Join(texts[1:], "\n")
	}
}

func normalizeNotificationLine(s string) string {
	s = strings.ReplaceAll(s, "\r\n", "\n")
	s = strings.ReplaceAll(s, "\r", "\n")
	parts := strings.Split(s, "\n")
	out := make([]string, 0, len(parts))
	for _, p := range parts {
		p = strings.TrimSpace(p)
		if p != "" {
			out = append(out, p)
		}
	}
	return strings.Join(out, " ")
}

func ResolveFriendlyAppName(primaryID, assetDisplayName string) string {
	if d := strings.TrimSpace(assetDisplayName); d != "" {
		return d
	}
	id := strings.TrimSpace(primaryID)
	low := strings.ToLower(id)
	switch {
	case low == "com.github.githubapp":
		return "GitHub / Copilot"
	case strings.Contains(low, "github") && !strings.Contains(low, "devhome"):
		return "GitHub"
	case strings.Contains(low, "msteams") || strings.Contains(low, "microsoft.teams"):
		return "Microsoft Teams"
	case strings.Contains(low, "visualstudiocode") || strings.HasSuffix(low, "!vscode"):
		return "Visual Studio Code"
	case strings.Contains(low, "outlook"):
		return "Outlook"
	case strings.Contains(low, "discord"):
		return "Discord"
	case strings.Contains(low, "slack"):
		return "Slack"
	case strings.Contains(low, "whatsapp"):
		return "WhatsApp"
	case strings.Contains(low, "telegram"):
		return "Telegram"
	case strings.Contains(low, "spotify"):
		return "Spotify"
	case strings.Contains(low, "chrome") && !strings.Contains(low, "http"):
		return "Google Chrome"
	case strings.Contains(low, "microsoftedge") && !strings.Contains(low, "devtools"):
		if idx := strings.Index(id, "http"); idx >= 0 {
			return "Edge · " + strings.TrimRight(id[idx:], "/")
		}
		return "Microsoft Edge"
	case strings.Contains(low, "firefox"):
		return "Firefox"
	case strings.Contains(low, "screensketch"):
		return "Captura de Tela"
	case strings.Contains(low, "skydrive") || strings.Contains(low, "onedrive"):
		return "OneDrive"
	case strings.Contains(low, "windows.defender"):
		return "Segurança do Windows"
	case strings.Contains(low, "com.nvidia"):
		return "NVIDIA App"
	case strings.Contains(low, "immersivecontrolpanel"):
		return "Configurações do Windows"
	case strings.Contains(low, "powertoys"):
		return "PowerToys"
	}

	// Clean UWP PackageFamilyName_publisher!EntryPoint -> readable name
	clean := id
	if bang := strings.IndexByte(clean, '!'); bang > 0 {
		clean = clean[:bang]
	}
	if us := strings.LastIndexByte(clean, '_'); us > 0 && len(clean)-us == 14 {
		clean = clean[:us]
	}
	if strings.ContainsAny(clean, `\/`) {
		base := filepath.Base(strings.ReplaceAll(clean, `\`, `/`))
		base = strings.TrimSuffix(base, ".exe")
		base = strings.TrimSuffix(base, ".EXE")
		if base != "" {
			return base
		}
	}
	clean = strings.TrimPrefix(clean, "Microsoft.Windows.")
	clean = strings.TrimPrefix(clean, "Microsoft.")
	if clean == "" {
		return id
	}
	return clean
}

// IsNoisyInternalHandler hides opaque Windows internal GUID / generated AUMID entries
// unless the user already selected them or they have emitted real notifications.
func IsNoisyInternalHandler(primaryID string) bool {
	low := strings.ToLower(strings.TrimSpace(primaryID))
	if low == "" {
		return true
	}
	if strings.HasPrefix(low, "notifyicongeneratedaumid_") {
		return true
	}
	if strings.Contains(low, "!cgdz") || strings.Contains(low, "!cgd") {
		// Edge random base64 profile collection duplicates (the clean DisplayName entry exists separately)
		return true
	}
	if strings.HasPrefix(low, "{") && strings.HasSuffix(low, "}") {
		return true
	}
	return false
}

func IsWellKnownUserApp(primaryID string) bool {
	low := strings.ToLower(strings.TrimSpace(primaryID))
	for _, kw := range []string{
		"com.github.githubapp",
		"msteams",
		"visualstudiocode",
		"outlook",
		"discord",
		"slack",
		"whatsapp",
		"telegram",
		"spotify",
		"chrome",
		"firefox",
		"microsoftedge.stable_8wekyb3d8bbwe!app",
		"skydrive.desktop",
	} {
		if strings.Contains(low, kw) {
			return true
		}
	}
	return false
}

// windowsFiletimeToUnixMs converts a Windows 100-ns FILETIME (since 1601-01-01 UTC) to Unix ms.
func windowsFiletimeToUnixMs(ft int64) int64 {
	const epochDiff100ns = 116444736000000000
	if ft <= epochDiff100ns {
		return 0
	}
	return (ft - epochDiff100ns) / 10000
}

// WellKnownDesktopApps provides starter presets so users can immediately select popular
// Windows apps (such as GitHub / Copilot) before the first live notification arrives.
var WellKnownDesktopApps = []SeenNotifyApp{
	{ID: "com.github.githubapp", DisplayName: "GitHub / Copilot"},
	{ID: "MSTeams_8wekyb3d8bbwe!MSTeams", DisplayName: "Microsoft Teams"},
	{ID: "Microsoft.VisualStudioCode", DisplayName: "Visual Studio Code"},
	{ID: "Microsoft.OutlookForWindows_8wekyb3d8bbwe!Microsoft.OutlookforWindows", DisplayName: "Outlook"},
	{ID: "com.squirrel.Discord.Discord", DisplayName: "Discord"},
	{ID: "5319275A.WhatsAppDesktop_cv1g1gvanyjgm!App", DisplayName: "WhatsApp"},
	{ID: "Telegram.TelegramDesktop", DisplayName: "Telegram"},
	{ID: "com.squirrel.slack.slack", DisplayName: "Slack"},
	{ID: "Microsoft.MicrosoftEdge.Stable_8wekyb3d8bbwe!App", DisplayName: "Microsoft Edge"},
	{ID: "Chrome", DisplayName: "Google Chrome"},
}
