//go:build windows

package main

import (
	"io"
	"os"
	"os/exec"
	"path/filepath"
	"strconv"
	"strings"
	"syscall"
	"time"
	"unsafe"
)

var (
	procFindWindowW      = modUser32.NewProc("FindWindowW")
	procGetWindowThread  = modUser32.NewProc("GetWindowThreadProcessId")
	procTerminateProcess = modKernel32.NewProc("TerminateProcess")
)

const (
	processTerminate = 0x0001
	trayClassName    = "Band9PcBridgeTrayWnd"
)

func pidFilePath() string {
	dir, err := os.UserConfigDir()
	if err != nil || dir == "" {
		dir = "."
	}
	return filepath.Join(dir, "Band9PcBridge", "bridge.pid")
}

// stopPreviousInstances cleanly shuts down any earlier Band 9 PC Bridge instance
// (graceful tray quit first so its notification icon is deleted cleanly, then verified
// PID fallback for headless instances).
func stopPreviousInstances() {
	myPID := uint32(os.Getpid())
	clsName, _ := syscall.UTF16PtrFromString(trayClassName)

	// 1. Gracefully signal any existing tray window(s) to remove their tray icon and quit
	for attempt := 0; attempt < 4; attempt++ {
		hwnd, _, _ := procFindWindowW.Call(uintptr(unsafe.Pointer(clsName)), 0)
		if hwnd == 0 {
			break
		}
		var pid uint32
		_, _, _ = procGetWindowThread.Call(hwnd, uintptr(unsafe.Pointer(&pid)))
		if pid == myPID {
			break
		}
		// Trigger the exact same clean quit path as clicking "Sair" in the tray menu
		_, _, _ = procPostMessageW.Call(hwnd, wmCommand, cmdQuit, 0)

		// Wait up to 1.5s for the old instance to tear down its tray icon & sockets
		deadline := time.Now().Add(1500 * time.Millisecond)
		for time.Now().Before(deadline) {
			cur, _, _ := procFindWindowW.Call(uintptr(unsafe.Pointer(clsName)), 0)
			if cur == 0 || cur != hwnd {
				break
			}
			time.Sleep(50 * time.Millisecond)
		}
		// If still stuck after graceful quit, force-terminate only that verified bridge PID
		stillThere, _, _ := procFindWindowW.Call(uintptr(unsafe.Pointer(clsName)), 0)
		if stillThere == hwnd && pid != 0 && pid != myPID {
			terminateBridgePid(pid)
			time.Sleep(150 * time.Millisecond)
		}
	}

	// 2. Fallback for headless instances via bridge.pid (only terminates verified band9-pc-bridge process!)
	if data, err := os.ReadFile(pidFilePath()); err == nil {
		if oldPid, err := strconv.Atoi(strings.TrimSpace(string(data))); err == nil && oldPid > 0 && uint32(oldPid) != myPID {
			terminateBridgePid(uint32(oldPid))
			time.Sleep(150 * time.Millisecond)
		}
	}
}

// ReplacePreviousInstance stops any earlier instance, records our PID, and keeps
// the Windows Autostart registry entry synced to the active executable path.
func ReplacePreviousInstance() {
	stopPreviousInstances()
	writeCurrentPid()

	if IsAutostartEnabled() {
		if exe, err := os.Executable(); err == nil && exe != "" {
			_ = SetAutostartEnabled(true, exe)
		}
	}
}

func terminateBridgePid(pid uint32) {
	if pid == 0 || pid == uint32(os.Getpid()) {
		return
	}
	exe := processExeBaseName(pid)
	if !strings.Contains(exe, "band9-pc-bridge") && !strings.Contains(exe, "pc-bridge") {
		return
	}
	h, _, _ := procOpenProcess.Call(processTerminate, 0, uintptr(pid))
	if h == 0 {
		return
	}
	defer procCloseHandle.Call(h)
	_, _, _ = procTerminateProcess.Call(h, 0)
}

func writeCurrentPid() {
	p := pidFilePath()
	_ = os.MkdirAll(filepath.Dir(p), 0o700)
	_ = os.WriteFile(p, []byte(strconv.Itoa(os.Getpid())), 0o600)
}

func canonicalInstallPath() string {
	base := os.Getenv("LOCALAPPDATA")
	if base == "" {
		if dir, err := os.UserConfigDir(); err == nil {
			base = dir
		} else {
			return ""
		}
	}
	return filepath.Join(base, "Band9PcBridge", "band9-pc-bridge.exe")
}

// SelfInstallAndRelaunch ensures Band 9 PC Bridge always runs from one canonical path
// (%LOCALAPPDATA%\Band9PcBridge\band9-pc-bridge.exe) so GitHub Store updates overwrite in place,
// Windows Firewall & Autostart stay stable across versions, and the downloaded installer is cleaned up.
// Returns true if this process installed itself and handed off execution (caller should exit).
func SelfInstallAndRelaunch() bool {
	target := canonicalInstallPath()
	if target == "" {
		return false
	}
	exe, err := os.Executable()
	if err != nil || exe == "" {
		return false
	}
	curAbs, _ := filepath.Abs(exe)
	tgtAbs, _ := filepath.Abs(target)
	if strings.EqualFold(curAbs, tgtAbs) {
		return false
	}

	// Shut down any currently running older instance first so target .exe is unlocked
	stopPreviousInstances()

	if err := os.MkdirAll(filepath.Dir(tgtAbs), 0o755); err != nil {
		return false
	}
	var copyErr error
	for i := 0; i < 12; i++ {
		copyErr = copyFileAtomic(curAbs, tgtAbs)
		if copyErr == nil {
			break
		}
		time.Sleep(150 * time.Millisecond)
	}
	if copyErr != nil {
		return false
	}

	if IsAutostartEnabled() {
		_ = SetAutostartEnabled(true, tgtAbs)
	}

	args := make([]string, 0, len(os.Args)+2)
	for i := 1; i < len(os.Args); i++ {
		if os.Args[i] == "--cleanup-src" {
			i++ // skip old value
			continue
		}
		if strings.HasPrefix(os.Args[i], "--cleanup-src=") {
			continue
		}
		args = append(args, os.Args[i])
	}
	args = append(args, "--cleanup-src", curAbs)

	cmd := exec.Command(tgtAbs, args...)
	if err := cmd.Start(); err != nil {
		return false
	}
	return true
}

func copyFileAtomic(src, dst string) error {
	in, err := os.Open(src)
	if err != nil {
		return err
	}
	defer in.Close()

	out, err := os.OpenFile(dst, os.O_CREATE|os.O_WRONLY|os.O_TRUNC, 0o755)
	if err != nil {
		return err
	}
	_, err = io.Copy(out, in)
	closeErr := out.Close()
	if err != nil {
		return err
	}
	return closeErr
}

func isSafeCleanupPath(absPath string) bool {
	if absPath == "" {
		return false
	}
	if tgt := canonicalInstallPath(); tgt != "" {
		if tgtAbs, err := filepath.Abs(tgt); err == nil && strings.EqualFold(absPath, tgtAbs) {
			return false
		}
	}
	base := strings.ToLower(filepath.Base(absPath))
	if !strings.HasPrefix(base, "band9-pc-bridge") || !strings.HasSuffix(base, ".exe") {
		return false
	}
	dirLow := strings.ToLower(filepath.Dir(absPath))
	return strings.Contains(dirLow, "downloads") || strings.Contains(dirLow, "temp")
}

// CleanupDownloadedInstaller safely removes the temporary versioned .exe from Downloads/Temp
// after a GitHub Store upgrade has copied itself into %LOCALAPPDATA%\Band9PcBridge\.
func CleanupDownloadedInstaller(srcPath string) {
	if srcPath == "" {
		return
	}
	abs, err := filepath.Abs(srcPath)
	if err != nil || !isSafeCleanupPath(abs) {
		return
	}
	go func() {
		for i := 0; i < 15; i++ {
			time.Sleep(300 * time.Millisecond)
			if err := os.Remove(abs); err == nil || os.IsNotExist(err) {
				return
			}
		}
	}()
}

func CleanupPidFile() {
	p := pidFilePath()
	if data, err := os.ReadFile(p); err == nil {
		if pid, err := strconv.Atoi(strings.TrimSpace(string(data))); err == nil && pid == os.Getpid() {
			_ = os.Remove(p)
		}
	}
}
