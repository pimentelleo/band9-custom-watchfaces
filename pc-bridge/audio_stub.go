//go:build !windows

package main

import "sync"

type MicSnapshot struct {
	Muted          bool
	InUse          bool
	ActiveApp      string
	ActiveMicCount int
	TotalMicCount  int
}

type AudioController interface {
	InspectMics() (MicSnapshot, error)
	GetMicMuted() (bool, error)
	SetMicMuted(muted bool) error
	ToggleMicMuted() (bool, error)
	GetMasterVolume() (int, error)
	SetMasterVolume(percent int) error
	SendMediaKey(action string) error
}

type stubAudioController struct {
	mu     sync.Mutex
	muted  bool
	volume int
}

func NewAudioController() AudioController {
	return &stubAudioController{volume: 50}
}

func (s *stubAudioController) InspectMics() (MicSnapshot, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	return MicSnapshot{Muted: s.muted, TotalMicCount: 1}, nil
}

func (s *stubAudioController) GetMicMuted() (bool, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.muted, nil
}

func (s *stubAudioController) SetMicMuted(muted bool) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.muted = muted
	return nil
}

func (s *stubAudioController) ToggleMicMuted() (bool, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.muted = !s.muted
	return s.muted, nil
}

func (s *stubAudioController) GetMasterVolume() (int, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.volume, nil
}

func (s *stubAudioController) SetMasterVolume(percent int) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	if percent < 0 {
		percent = 0
	} else if percent > 100 {
		percent = 100
	}
	s.volume = percent
	return nil
}

func (s *stubAudioController) SendMediaKey(action string) error { return nil }
func IsAutostartEnabled() bool                                   { return false }
func SetAutostartEnabled(enable bool, exePath string) error      { return nil }
