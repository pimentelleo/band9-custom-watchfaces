package main

import (
	"bufio"
	"crypto/rand"
	"crypto/sha1"
	"encoding/base64"
	"encoding/binary"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net"
	"net/url"
	"strings"
	"sync"
	"time"
)

// Pure-stdlib RFC 6455 WebSocket client for Microsoft Teams Local Third-Party App API
// (ws://127.0.0.1:8124). Zero external dependencies, automatic quiet reconnect.

type TeamsState struct {
	Connected     bool `json:"teamsConnected"`
	InMeeting     bool `json:"teamsInMeeting"`
	IsMuted       bool `json:"teamsMuted"`
	IsHandRaised  bool `json:"teamsHandRaised"`
	CanToggleMute bool `json:"teamsCanToggleMute"`
	CanToggleHand bool `json:"teamsCanToggleHand"`
}

type TeamsClient struct {
	cfgStore *ConfigStore
	mu       sync.RWMutex
	writeMu  sync.Mutex
	conn     net.Conn
	state    TeamsState
	stopCh   chan struct{}
	reqID    int
	onChange func()
}

func NewTeamsClient(cfgStore *ConfigStore, onChange func()) *TeamsClient {
	return &TeamsClient{
		cfgStore: cfgStore,
		stopCh:   make(chan struct{}),
		onChange: onChange,
	}
}

func (tc *TeamsClient) Start() {
	go tc.loop()
}

func (tc *TeamsClient) Stop() {
	select {
	case <-tc.stopCh:
	default:
		close(tc.stopCh)
	}
	tc.mu.Lock()
	if tc.conn != nil {
		_ = tc.conn.Close()
		tc.conn = nil
	}
	tc.mu.Unlock()
}

func (tc *TeamsClient) State() TeamsState {
	tc.mu.RLock()
	defer tc.mu.RUnlock()
	return tc.state
}

func (tc *TeamsClient) SendAction(action string) error {
	tc.mu.RLock()
	conn := tc.conn
	tc.mu.RUnlock()
	if conn == nil {
		return errors.New("teams websocket not connected")
	}
	tc.writeMu.Lock()
	defer tc.writeMu.Unlock()
	tc.reqID++
	payload, _ := json.Marshal(map[string]any{
		"apiVersion": "1.0.0",
		"service":    "call",
		"action":     action,
		"requestId":  tc.reqID,
	})
	_ = conn.SetWriteDeadline(time.Now().Add(2 * time.Second))
	return wsWriteText(conn, payload)
}

func (tc *TeamsClient) ToggleMute() error { return tc.SendAction("toggle-mute") }
func (tc *TeamsClient) ToggleHand() error { return tc.SendAction("toggle-hand") }

func (tc *TeamsClient) loop() {
	for {
		select {
		case <-tc.stopCh:
			return
		default:
		}
		tc.connectAndServe()
		select {
		case <-tc.stopCh:
			return
		case <-time.After(5 * time.Second):
		}
	}
}

func (tc *TeamsClient) connectAndServe() {
	tok := tc.cfgStore.Get().TeamsToken
	q := url.Values{}
	q.Set("protocol-version", "2.0.0")
	q.Set("manufacturer", "Band9Companion")
	q.Set("device", "Band9Active")
	q.Set("app", "Band9PcBridge")
	q.Set("app-version", AppVersion)
	if tok != "" {
		q.Set("token", tok)
	}

	conn, br, err := wsDial("127.0.0.1:8124", "/?"+q.Encode(), 2*time.Second)
	if err != nil {
		return
	}
	tc.mu.Lock()
	tc.conn = conn
	tc.state.Connected = true
	tc.mu.Unlock()
	if tc.onChange != nil {
		tc.onChange()
	}

	defer func() {
		_ = conn.Close()
		tc.mu.Lock()
		tc.conn = nil
		tc.state = TeamsState{}
		tc.mu.Unlock()
		if tc.onChange != nil {
			tc.onChange()
		}
	}()

	for {
		op, msg, err := wsReadFrame(br)
		if err != nil {
			return
		}
		switch op {
		case 0x8: // close
			return
		case 0x9: // ping -> pong
			tc.writeMu.Lock()
			_ = wsWriteFrame(conn, 0xA, msg)
			tc.writeMu.Unlock()
		case 0x1: // text JSON
			tc.handleMessage(msg)
		}
	}
}

func (tc *TeamsClient) handleMessage(raw []byte) {
	var msg struct {
		TokenRefresh  string `json:"tokenRefresh"`
		MeetingUpdate *struct {
			MeetingState *struct {
				IsMuted       bool `json:"isMuted"`
				IsHandRaised  bool `json:"isHandRaised"`
				IsInMeeting   bool `json:"isInMeeting"`
			} `json:"meetingState"`
			MeetingPermissions *struct {
				CanToggleMute bool `json:"canToggleMute"`
				CanToggleHand bool `json:"canToggleHand"`
			} `json:"meetingPermissions"`
		} `json:"meetingUpdate"`
	}
	if err := json.Unmarshal(raw, &msg); err != nil {
		return
	}
	if msg.TokenRefresh != "" {
		tc.cfgStore.SetTeamsToken(msg.TokenRefresh)
	}
	if msg.MeetingUpdate != nil {
		tc.mu.Lock()
		tc.state.Connected = true
		if ms := msg.MeetingUpdate.MeetingState; ms != nil {
			tc.state.InMeeting = ms.IsInMeeting
			tc.state.IsMuted = ms.IsMuted
			tc.state.IsHandRaised = ms.IsHandRaised
		}
		if mp := msg.MeetingUpdate.MeetingPermissions; mp != nil {
			tc.state.CanToggleMute = mp.CanToggleMute
			tc.state.CanToggleHand = mp.CanToggleHand
		}
		tc.mu.Unlock()
		if tc.onChange != nil {
			tc.onChange()
		}
	}
}

// ============================================================================
// Minimal RFC 6455 WebSocket Client (Go stdlib only)
// ============================================================================

func wsDial(addr, path string, timeout time.Duration) (net.Conn, *bufio.Reader, error) {
	conn, err := net.DialTimeout("tcp", addr, timeout)
	if err != nil {
		return nil, nil, err
	}
	_ = conn.SetDeadline(time.Now().Add(timeout))

	keyBytes := make([]byte, 16)
	_, _ = rand.Read(keyBytes)
	wsKey := base64.StdEncoding.EncodeToString(keyBytes)

	req := fmt.Sprintf(
		"GET %s HTTP/1.1\r\nHost: %s\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: %s\r\nSec-WebSocket-Version: 13\r\n\r\n",
		path, addr, wsKey,
	)
	if _, err := conn.Write([]byte(req)); err != nil {
		_ = conn.Close()
		return nil, nil, err
	}

	br := bufio.NewReader(conn)
	statusLine, err := br.ReadString('\n')
	if err != nil || !strings.Contains(statusLine, "101") {
		_ = conn.Close()
		return nil, nil, errors.New("websocket upgrade rejected")
	}

	expectedAccept := wsComputeAccept(wsKey)
	gotAccept := ""
	for {
		line, err := br.ReadString('\n')
		if err != nil {
			_ = conn.Close()
			return nil, nil, err
		}
		trimmed := strings.TrimSpace(line)
		if trimmed == "" {
			break
		}
		if strings.HasPrefix(strings.ToLower(trimmed), "sec-websocket-accept:") {
			gotAccept = strings.TrimSpace(trimmed[len("sec-websocket-accept:"):])
		}
	}
	if gotAccept != expectedAccept {
		_ = conn.Close()
		return nil, nil, errors.New("invalid Sec-WebSocket-Accept")
	}
	_ = conn.SetDeadline(time.Time{})
	return conn, br, nil
}

func wsComputeAccept(key string) string {
	h := sha1.Sum([]byte(key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"))
	return base64.StdEncoding.EncodeToString(h[:])
}

func wsWriteText(w io.Writer, payload []byte) error {
	return wsWriteFrame(w, 0x1, payload)
}

func wsWriteFrame(w io.Writer, opcode byte, payload []byte) error {
	var hdr []byte
	hdr = append(hdr, 0x80|(opcode&0x0F))
	n := len(payload)
	switch {
	case n < 126:
		hdr = append(hdr, 0x80|byte(n))
	case n <= 0xFFFF:
		hdr = append(hdr, 0x80|126, byte(n>>8), byte(n))
	default:
		var b [8]byte
		binary.BigEndian.PutUint64(b[:], uint64(n))
		hdr = append(hdr, 0x80|127)
		hdr = append(hdr, b[:]...)
	}
	var mask [4]byte
	_, _ = rand.Read(mask[:])
	hdr = append(hdr, mask[:]...)
	masked := make([]byte, n)
	for i := 0; i < n; i++ {
		masked[i] = payload[i] ^ mask[i%4]
	}
	if _, err := w.Write(hdr); err != nil {
		return err
	}
	_, err := w.Write(masked)
	return err
}

func wsReadFrame(r *bufio.Reader) (byte, []byte, error) {
	var b [2]byte
	if _, err := io.ReadFull(r, b[:]); err != nil {
		return 0, nil, err
	}
	opcode := b[0] & 0x0F
	masked := (b[1] & 0x80) != 0
	length := uint64(b[1] & 0x7F)
	switch length {
	case 126:
		var ext [2]byte
		if _, err := io.ReadFull(r, ext[:]); err != nil {
			return 0, nil, err
		}
		length = uint64(binary.BigEndian.Uint16(ext[:]))
	case 127:
		var ext [8]byte
		if _, err := io.ReadFull(r, ext[:]); err != nil {
			return 0, nil, err
		}
		length = binary.BigEndian.Uint64(ext[:])
	}
	if length > 1<<20 {
		return 0, nil, errors.New("websocket frame too large")
	}
	var mask [4]byte
	if masked {
		if _, err := io.ReadFull(r, mask[:]); err != nil {
			return 0, nil, err
		}
	}
	payload := make([]byte, length)
	if _, err := io.ReadFull(r, payload); err != nil {
		return 0, nil, err
	}
	if masked {
		for i := range payload {
			payload[i] ^= mask[i%4]
		}
	}
	return opcode, payload, nil
}
