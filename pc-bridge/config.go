package main

import (
	"crypto/rand"
	"encoding/json"
	"net"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"sync"
)

const (
	AppVersion    = "2.19.0"
	DefaultPort   = 8942
	DiscoveryPort = 8943
)

type SeenNotifyApp struct {
	ID          string `json:"id"`
	DisplayName string `json:"displayName,omitempty"`
	ToastCount  int    `json:"toastCount,omitempty"`
}

type Config struct {
	Port              int             `json:"port"`
	Pin               string          `json:"pin"`
	TeamsToken        string          `json:"teams_token,omitempty"`
	NotifyAllowedApps []string        `json:"notify_allowed_apps,omitempty"`
	SeenNotifyApps    []SeenNotifyApp `json:"seen_notify_apps,omitempty"`
}

type ConfigStore struct {
	mu   sync.RWMutex
	path string
	cfg  Config
}

func defaultConfigPath() string {
	dir, err := os.UserConfigDir()
	if err != nil || dir == "" {
		dir = "."
	}
	return filepath.Join(dir, "Band9PcBridge", "config.json")
}

func LoadConfigStore(path string) (*ConfigStore, error) {
	if path == "" {
		path = defaultConfigPath()
	}
	cs := &ConfigStore{
		path: path,
		cfg: Config{
			Port: DefaultPort,
		},
	}
	if data, err := os.ReadFile(path); err == nil {
		_ = json.Unmarshal(data, &cs.cfg)
	}
	changed := false
	if cs.cfg.Port <= 0 || cs.cfg.Port > 65535 {
		cs.cfg.Port = DefaultPort
		changed = true
	}
	if len(strings.TrimSpace(cs.cfg.Pin)) < 6 {
		cs.cfg.Pin = generatePin()
		changed = true
	}
	if changed {
		_ = cs.saveLocked()
	}
	return cs, nil
}

func (cs *ConfigStore) Get() Config {
	cs.mu.RLock()
	defer cs.mu.RUnlock()
	return cs.cfg
}

func (cs *ConfigStore) SetTeamsToken(tok string) {
	tok = strings.TrimSpace(tok)
	if tok == "" {
		return
	}
	cs.mu.Lock()
	defer cs.mu.Unlock()
	if cs.cfg.TeamsToken == tok {
		return
	}
	cs.cfg.TeamsToken = tok
	_ = cs.saveLocked()
}

func (cs *ConfigStore) RegeneratePin() string {
	cs.mu.Lock()
	defer cs.mu.Unlock()
	cs.cfg.Pin = generatePin()
	_ = cs.saveLocked()
	return cs.cfg.Pin
}

func (cs *ConfigStore) GetSeenNotifyApps() []SeenNotifyApp {
	cs.mu.RLock()
	defer cs.mu.RUnlock()
	out := make([]SeenNotifyApp, len(cs.cfg.SeenNotifyApps))
	copy(out, cs.cfg.SeenNotifyApps)
	return out
}

func (cs *ConfigStore) RecordSeenNotifyApp(appID, displayName string, incrementCount bool) {
	id := strings.TrimSpace(appID)
	if id == "" {
		return
	}
	disp := strings.TrimSpace(displayName)
	low := strings.ToLower(id)

	cs.mu.Lock()
	defer cs.mu.Unlock()
	for i := range cs.cfg.SeenNotifyApps {
		if strings.ToLower(cs.cfg.SeenNotifyApps[i].ID) == low {
			changed := false
			if disp != "" && cs.cfg.SeenNotifyApps[i].DisplayName != disp {
				cs.cfg.SeenNotifyApps[i].DisplayName = disp
				changed = true
			}
			if incrementCount {
				cs.cfg.SeenNotifyApps[i].ToastCount++
				changed = true
			}
			if changed {
				_ = cs.saveLocked()
			}
			return
		}
	}
	cnt := 0
	if incrementCount {
		cnt = 1
	}
	cs.cfg.SeenNotifyApps = append(cs.cfg.SeenNotifyApps, SeenNotifyApp{
		ID:          id,
		DisplayName: disp,
		ToastCount:  cnt,
	})
	if len(cs.cfg.SeenNotifyApps) > 120 {
		cs.cfg.SeenNotifyApps = cs.cfg.SeenNotifyApps[len(cs.cfg.SeenNotifyApps)-120:]
	}
	_ = cs.saveLocked()
}

func (cs *ConfigStore) GetNotifyAllowedApps() []string {
	cs.mu.RLock()
	defer cs.mu.RUnlock()
	out := make([]string, len(cs.cfg.NotifyAllowedApps))
	copy(out, cs.cfg.NotifyAllowedApps)
	return out
}

func (cs *ConfigStore) SetNotifyAllowedApps(apps []string) []string {
	seen := make(map[string]struct{}, len(apps))
	clean := make([]string, 0, len(apps))
	for _, raw := range apps {
		id := strings.TrimSpace(raw)
		if id == "" {
			continue
		}
		key := strings.ToLower(id)
		if _, dup := seen[key]; dup {
			continue
		}
		seen[key] = struct{}{}
		clean = append(clean, id)
	}
	sort.Slice(clean, func(i, j int) bool {
		return strings.ToLower(clean[i]) < strings.ToLower(clean[j])
	})

	cs.mu.Lock()
	cs.cfg.NotifyAllowedApps = clean
	_ = cs.saveLocked()
	cs.mu.Unlock()
	return clean
}

func (cs *ConfigStore) IsNotifyAppAllowed(appID string) bool {
	want := strings.ToLower(strings.TrimSpace(appID))
	if want == "" {
		return false
	}
	cs.mu.RLock()
	defer cs.mu.RUnlock()
	for _, a := range cs.cfg.NotifyAllowedApps {
		if strings.ToLower(a) == want {
			return true
		}
	}
	return false
}

func (cs *ConfigStore) saveLocked() error {
	if err := os.MkdirAll(filepath.Dir(cs.path), 0o700); err != nil {
		return err
	}
	data, err := json.MarshalIndent(cs.cfg, "", "  ")
	if err != nil {
		return err
	}
	return os.WriteFile(cs.path, data, 0o600)
}

func generatePin() string {
	const alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
	buf := make([]byte, 8)
	_, _ = rand.Read(buf)
	out := make([]byte, 9)
	for i := 0; i < 4; i++ {
		out[i] = alphabet[int(buf[i])%len(alphabet)]
	}
	out[4] = '-'
	for i := 0; i < 4; i++ {
		out[5+i] = alphabet[int(buf[4+i])%len(alphabet)]
	}
	return string(out)
}

func normalizePin(pin string) string {
	s := strings.ToUpper(strings.TrimSpace(pin))
	s = strings.ReplaceAll(s, " ", "")
	s = strings.ReplaceAll(s, "-", "")
	return s
}

type LanAdapter struct {
	IP  string
	MAC string
}

func getLocalLanAdapters() []LanAdapter {
	var adapters []LanAdapter
	ifaces, err := net.Interfaces()
	if err != nil {
		return adapters
	}
	for _, iface := range ifaces {
		if (iface.Flags&net.FlagUp) == 0 || (iface.Flags&net.FlagLoopback) != 0 {
			continue
		}
		nameLow := strings.ToLower(iface.Name)
		if strings.Contains(nameLow, "vethernet") || strings.Contains(nameLow, "wsl") || strings.Contains(nameLow, "docker") {
			continue
		}
		mac := strings.ToUpper(iface.HardwareAddr.String())
		addrs, err := iface.Addrs()
		if err != nil {
			continue
		}
		for _, a := range addrs {
			ipNet, ok := a.(*net.IPNet)
			if !ok {
				continue
			}
			v4 := ipNet.IP.To4()
			if v4 == nil || v4.IsLoopback() || v4.IsLinkLocalUnicast() {
				continue
			}
			if v4.IsPrivate() {
				adapters = append(adapters, LanAdapter{IP: v4.String(), MAC: mac})
			}
		}
	}
	return adapters
}

func getLocalLanIPs() []string {
	adapters := getLocalLanAdapters()
	ips := make([]string, 0, len(adapters))
	for _, a := range adapters {
		ips = append(ips, a.IP)
	}
	return ips
}

func getLocalLanMacs() []string {
	adapters := getLocalLanAdapters()
	seen := make(map[string]bool)
	var macs []string
	for _, a := range adapters {
		if a.MAC != "" && !seen[a.MAC] {
			seen[a.MAC] = true
			macs = append(macs, a.MAC)
		}
	}
	return macs
}
