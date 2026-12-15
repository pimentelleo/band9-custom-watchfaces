//go:build !windows

package main

type WindowsNotificationWatcher struct{}

func NewWindowsNotificationWatcher(_ *ConfigStore, _ *NotificationHub) *WindowsNotificationWatcher {
	return &WindowsNotificationWatcher{}
}

func (w *WindowsNotificationWatcher) Start() {}
func (w *WindowsNotificationWatcher) Stop()  {}

func ListWindowsNotifyApps(cfgStore *ConfigStore) ([]WindowsNotifyApp, error) {
	allowed := cfgStore.GetNotifyAllowedApps()
	out := make([]WindowsNotifyApp, 0, len(allowed))
	for _, id := range allowed {
		out = append(out, WindowsNotifyApp{
			ID:          id,
			DisplayName: ResolveFriendlyAppName(id, ""),
			Featured:    true,
			Allowed:     true,
		})
	}
	return out, nil
}
