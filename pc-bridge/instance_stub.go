//go:build !windows

package main

func ReplacePreviousInstance()          {}
func CleanupPidFile()                   {}
func SelfInstallAndRelaunch() bool      { return false }
func CleanupDownloadedInstaller(string) {}
