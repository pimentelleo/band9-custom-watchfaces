//go:build !windows

package main

func HandleSingleInstance() bool { return false }
func CleanupPidFile()            {}
