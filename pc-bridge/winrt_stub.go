//go:build !windows

package main

import (
	"sort"
	"strings"
)

func IsPackagedMSIX() bool                         { return false }
func IsAutostartEnabled() bool                     { return false }
func SetAutostartEnabled(_ bool, _ string) error   { return nil }
func GetNotificationAccessStatus() string          { return "unpackaged" }
func RequestNotificationAccess() (string, error)   { return "unpackaged", nil }

type WindowsNotificationWatcher struct{}

func NewWindowsNotificationWatcher(_ *ConfigStore, _ *NotificationHub, _ func()) *WindowsNotificationWatcher {
	return &WindowsNotificationWatcher{}
}

func (w *WindowsNotificationWatcher) Start()                          {}
func (w *WindowsNotificationWatcher) Stop()                           {}
func (w *WindowsNotificationWatcher) RevalidateAccess() (string, error) { return "unpackaged", nil }

func ListWindowsNotifyApps(cfgStore *ConfigStore) ([]WindowsNotifyApp, error) {
	allowedSet := make(map[string]struct{})
	for _, a := range cfgStore.GetNotifyAllowedApps() {
		allowedSet[strings.ToLower(a)] = struct{}{}
	}
	byID := make(map[string]WindowsNotifyApp)
	for _, preset := range WellKnownDesktopApps {
		low := strings.ToLower(preset.ID)
		_, ok := allowedSet[low]
		byID[low] = WindowsNotifyApp{
			ID:          preset.ID,
			DisplayName: preset.DisplayName,
			Featured:    true,
			Allowed:     ok,
		}
	}
	for _, seen := range cfgStore.GetSeenNotifyApps() {
		low := strings.ToLower(seen.ID)
		_, ok := allowedSet[low]
		byID[low] = WindowsNotifyApp{
			ID:          seen.ID,
			DisplayName: ResolveFriendlyAppName(seen.ID, seen.DisplayName),
			ToastCount:  seen.ToastCount,
			Featured:    true,
			Allowed:     ok,
		}
	}
	for _, a := range cfgStore.GetNotifyAllowedApps() {
		low := strings.ToLower(a)
		if _, exists := byID[low]; !exists {
			byID[low] = WindowsNotifyApp{
				ID:          a,
				DisplayName: ResolveFriendlyAppName(a, ""),
				Featured:    true,
				Allowed:     true,
			}
		}
	}
	out := make([]WindowsNotifyApp, 0, len(byID))
	for _, a := range byID {
		out = append(out, a)
	}
	sort.Slice(out, func(i, j int) bool {
		if out[i].Allowed != out[j].Allowed {
			return out[i].Allowed
		}
		return strings.ToLower(out[i].DisplayName) < strings.ToLower(out[j].DisplayName)
	})
	return out, nil
}
