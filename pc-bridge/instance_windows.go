//go:build windows

package main

import (
	"os"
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

func processFullImagePath(pid uint32) string {
	if pid == 0 {
		return ""
	}
	h, _, _ := procOpenProcess.Call(processQueryLimitedInformation, 0, uintptr(pid))
	if h == 0 {
		return ""
	}
	defer procCloseHandle.Call(h)
	buf := make([]uint16, 512)
	sz := uint32(len(buf))
	ok, _, _ := procQueryFullProcessImageNameW.Call(h, 0, uintptr(unsafe.Pointer(&buf[0])), uintptr(unsafe.Pointer(&sz)))
	if ok == 0 || sz == 0 {
		return ""
	}
	return syscall.UTF16ToString(buf[:sz])
}

// HandleSingleInstance checks for an already-running Band 9 PC Bridge instance.
// - If an instance from the exact same executable path is already running, asks it to open
//   its local dashboard and returns true (caller should exit without disrupting tray/SSE).
// - If an older instance from a different path (e.g. legacy pre-MSIX binary) is running,
//   gracefully closes it so this MSIX instance takes over cleanly, then returns false.
func HandleSingleInstance() bool {
	myPID := uint32(os.Getpid())
	myExe, _ := os.Executable()
	myAbs, _ := filepath.Abs(myExe)
	clsName, _ := syscall.UTF16PtrFromString(trayClassName)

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

		// Same installed MSIX executable already running -> focus/open its dashboard and exit!
		if otherPath := processFullImagePath(pid); otherPath != "" && myAbs != "" {
			otherAbs, _ := filepath.Abs(otherPath)
			if strings.EqualFold(otherAbs, myAbs) {
				_, _, _ = procPostMessageW.Call(hwnd, wmCommand, cmdOpenDashboard, 0)
				return true
			}
		}

		// Different/older instance -> gracefully quit it so ports 8942/8943 release cleanly
		_, _, _ = procPostMessageW.Call(hwnd, wmCommand, cmdQuit, 0)
		deadline := time.Now().Add(1500 * time.Millisecond)
		for time.Now().Before(deadline) {
			cur, _, _ := procFindWindowW.Call(uintptr(unsafe.Pointer(clsName)), 0)
			if cur == 0 || cur != hwnd {
				break
			}
			time.Sleep(50 * time.Millisecond)
		}
		stillThere, _, _ := procFindWindowW.Call(uintptr(unsafe.Pointer(clsName)), 0)
		if stillThere == hwnd && pid != 0 && pid != myPID {
			terminateBridgePid(pid)
			time.Sleep(150 * time.Millisecond)
		}
	}

	// Headless fallback via bridge.pid
	if data, err := os.ReadFile(pidFilePath()); err == nil {
		if oldPid, err := strconv.Atoi(strings.TrimSpace(string(data))); err == nil && oldPid > 0 && uint32(oldPid) != myPID {
			terminateBridgePid(uint32(oldPid))
			time.Sleep(150 * time.Millisecond)
		}
	}

	writeCurrentPid()
	return false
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

func CleanupPidFile() {
	p := pidFilePath()
	if data, err := os.ReadFile(p); err == nil {
		if pid, err := strconv.Atoi(strings.TrimSpace(string(data))); err == nil && pid == os.Getpid() {
			_ = os.Remove(p)
		}
	}
}
