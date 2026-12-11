//go:build !windows

package main

func EnsureUserInstallations(_ *ConfigStore, _ string) {}
func RunUninstall(_ bool) error                        { return nil }
func ShowTrayBalloon(_, _ string)                      {}
