//go:build !windows

package main

import (
	"os"
	"os/signal"
	"syscall"
)

func NotifyTrayUpdated()               {}
func OpenWindowsNotificationSettings() {}

func RunTrayLoop(_ *BridgeServer) error {
	ch := make(chan os.Signal, 1)
	signal.Notify(ch, syscall.SIGINT, syscall.SIGTERM)
	<-ch
	return nil
}
