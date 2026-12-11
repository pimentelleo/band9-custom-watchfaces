package main

import (
	"crypto/rand"
	"encoding/json"
	"net"
	"os"
	"path/filepath"
	"strings"
	"sync"
)

const (
	AppVersion    = "2.15.0"
	DefaultPort   = 8942
	DiscoveryPort = 8943
)

type Config struct {
	Port                   int    `json:"port"`
	Pin                    string `json:"pin"`
	TeamsToken             string `json:"teams_token,omitempty"`
	DesktopShortcutCreated bool   `json:"desktop_shortcut_created,omitempty"`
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

func (cs *ConfigStore) MarkDesktopShortcutCreated() {
	cs.mu.Lock()
	defer cs.mu.Unlock()
	if cs.cfg.DesktopShortcutCreated {
		return
	}
	cs.cfg.DesktopShortcutCreated = true
	_ = cs.saveLocked()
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
