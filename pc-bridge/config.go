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
	AppVersion    = "2.13.1"
	DefaultPort   = 8942
	DiscoveryPort = 8943
)

type Config struct {
	Port       int    `json:"port"`
	Pin        string `json:"pin"`
	TeamsToken string `json:"teams_token,omitempty"`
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

func getLocalLanIPs() []string {
	var ips []string
	ifaces, err := net.Interfaces()
	if err != nil {
		return ips
	}
	for _, iface := range ifaces {
		if (iface.Flags&net.FlagUp) == 0 || (iface.Flags&net.FlagLoopback) != 0 {
			continue
		}
		nameLow := strings.ToLower(iface.Name)
		if strings.Contains(nameLow, "vethernet") || strings.Contains(nameLow, "wsl") || strings.Contains(nameLow, "docker") {
			continue
		}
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
				ips = append(ips, v4.String())
			}
		}
	}
	return ips
}
