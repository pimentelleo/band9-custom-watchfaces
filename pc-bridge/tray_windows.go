//go:build windows

package main

import (
	"fmt"
	"os"
	"runtime"
	"sync"
	"syscall"
	"unsafe"
)

// Pure-Go Windows System Tray icon & context menu via shell32.dll + user32.dll (zero CGO!).

var (
	modShell32 = syscall.NewLazyDLL("shell32.dll")
	modKernel32 = syscall.NewLazyDLL("kernel32.dll")
	modGdi32   = syscall.NewLazyDLL("gdi32.dll")

	procShellNotifyIconW = modShell32.NewProc("Shell_NotifyIconW")
	procShellExecuteW    = modShell32.NewProc("ShellExecuteW")

	procGetModuleHandleW      = modKernel32.NewProc("GetModuleHandleW")
	procRegisterClassExW      = modUser32.NewProc("RegisterClassExW")
	procCreateWindowExW       = modUser32.NewProc("CreateWindowExW")
	procDestroyWindow         = modUser32.NewProc("DestroyWindow")
	procDefWindowProcW        = modUser32.NewProc("DefWindowProcW")
	procGetMessageW           = modUser32.NewProc("GetMessageW")
	procTranslateMessage      = modUser32.NewProc("TranslateMessage")
	procDispatchMessageW      = modUser32.NewProc("DispatchMessageW")
	procPostQuitMessage       = modUser32.NewProc("PostQuitMessage")
	procPostMessageW          = modUser32.NewProc("PostMessageW")
	procCreatePopupMenu       = modUser32.NewProc("CreatePopupMenu")
	procAppendMenuW           = modUser32.NewProc("AppendMenuW")
	procTrackPopupMenu        = modUser32.NewProc("TrackPopupMenu")
	procDestroyMenu           = modUser32.NewProc("DestroyMenu")
	procGetCursorPos          = modUser32.NewProc("GetCursorPos")
	procSetForegroundWindow   = modUser32.NewProc("SetForegroundWindow")
	procCreateIconIndirect    = modUser32.NewProc("CreateIconIndirect")
	procDestroyIcon           = modUser32.NewProc("DestroyIcon")
	procCreateBitmap          = modGdi32.NewProc("CreateBitmap")
	procDeleteObject          = modGdi32.NewProc("DeleteObject")
)

const (
	wmDestroy     = 0x0002
	wmCommand     = 0x0111
	wmApp         = 0x8000
	wmTrayIcon    = wmApp + 1
	wmRefreshTray = wmApp + 2
	wmShowBalloon = wmApp + 3
	wmLButtonUp   = 0x0202
	wmRButtonUp   = 0x0205

	nimAdd    = 0x00000000
	nimModify = 0x00000001
	nimDelete = 0x00000002

	nifMessage = 0x00000001
	nifIcon    = 0x00000002
	nifTip     = 0x00000004
	nifInfo    = 0x00000010

	mfString    = 0x00000000
	mfSeparator = 0x00000800
	mfGrayed    = 0x00000001
	mfChecked   = 0x00000008

	tpmRightButton = 0x0002
	tpmBottomAlign = 0x0020

	cmdOpenDashboard = 1001
	cmdToggleMute    = 1002
	cmdToggleStartup = 1003
	cmdRegenPin      = 1004
	cmdQuit          = 1005
	cmdCheckUpdate   = 1006
	cmdInstallUpdate = 1007
)

type wndClassExW struct {
	cbSize        uint32
	style         uint32
	lpfnWndProc   uintptr
	cbClsExtra    int32
	cbWndExtra    int32
	hInstance     uintptr
	hIcon         uintptr
	hCursor       uintptr
	hbrBackground uintptr
	lpszMenuName  *uint16
	lpszClassName *uint16
	hIconSm       uintptr
}

type point struct {
	x, y int32
}

type winMsg struct {
	hwnd    uintptr
	message uint32
	wParam  uintptr
	lParam  uintptr
	time    uint32
	pt      point
}

type notifyIconDataW struct {
	cbSize           uint32
	hWnd             uintptr
	uID              uint32
	uFlags           uint32
	uCallbackMessage uint32
	hIcon            uintptr
	szTip            [128]uint16
	dwState          uint32
	dwStateMask      uint32
	szInfo           [256]uint16
	uVersion         uint32
	szInfoTitle      [64]uint16
	dwInfoFlags      uint32
}

type iconInfo struct {
	fIcon    int32
	xHotspot uint32
	yHotspot uint32
	hbmMask  uintptr
	hbmColor uintptr
}

var (
	trayHwnd            uintptr
	trayBridge          *BridgeServer
	trayIconLive        uintptr
	trayIconMuted       uintptr
	balloonMu           sync.Mutex
	pendingBalloonTitle string
	pendingBalloonBody  string
)

func createChronoIcon(muted bool) uintptr {
	const sz = 16
	pixels := make([]uint32, sz*sz)
	mask := make([]byte, sz*(sz/8))
	// ARGB pixels (BGRA in memory on little-endian)
	accent := uint32(0xFF5CE08C) // Chrono Mint when mic active
	if muted {
		accent = uint32(0xFFF43F5E) // Coral Red when mic muted
	}
	for y := 0; y < sz; y++ {
		for x := 0; x < sz; x++ {
			dx := float64(x) - 7.5
			dy := float64(y) - 7.5
			dist2 := dx*dx + dy*dy
			if dist2 <= 7.4*7.4 {
				col := uint32(0xFF141A21) // dark watch body
				if dist2 >= 5.6*5.6 || dist2 <= 3.1*3.1 {
					col = accent
				}
				pixels[y*sz+x] = col
			} else {
				pixels[y*sz+x] = 0
				mask[y*2+(x/8)] |= 1 << uint(7-(x%8))
			}
		}
	}
	hColor, _, _ := procCreateBitmap.Call(sz, sz, 1, 32, uintptr(unsafe.Pointer(&pixels[0])))
	hMask, _, _ := procCreateBitmap.Call(sz, sz, 1, 1, uintptr(unsafe.Pointer(&mask[0])))
	ii := iconInfo{fIcon: 1, hbmMask: hMask, hbmColor: hColor}
	hIcon, _, _ := procCreateIconIndirect.Call(uintptr(unsafe.Pointer(&ii)))
	_, _, _ = procDeleteObject.Call(hColor)
	_, _, _ = procDeleteObject.Call(hMask)
	return hIcon
}

func copyUTF16(dst []uint16, s string) {
	u, _ := syscall.UTF16FromString(s)
	for i := range dst {
		dst[i] = 0
	}
	for i := 0; i < len(u) && i < len(dst)-1; i++ {
		dst[i] = u[i]
	}
}

func openURL(u string) {
	verb, _ := syscall.UTF16PtrFromString("open")
	target, _ := syscall.UTF16PtrFromString(u)
	_, _, _ = procShellExecuteW.Call(0, uintptr(unsafe.Pointer(verb)), uintptr(unsafe.Pointer(target)), 0, 0, 1)
}

func refreshTrayIcon(showBalloon bool, balloonTitle, balloonBody string) {
	if trayHwnd == 0 || trayBridge == nil {
		return
	}
	st := trayBridge.BuildStatus("")
	cfg := trayBridge.GetConfig()
	icon := trayIconLive
	stateTxt := "Mic ATIVO"
	if st.EffectiveMuted {
		icon = trayIconMuted
		stateTxt = "Mic MUTADO"
	}
	tip := fmt.Sprintf("Band 9 PC Bridge · %s · PIN %s", stateTxt, cfg.Pin)
	var nid notifyIconDataW
	nid.cbSize = uint32(unsafe.Sizeof(nid))
	nid.hWnd = trayHwnd
	nid.uID = 1
	nid.uFlags = nifIcon | nifTip
	nid.hIcon = icon
	copyUTF16(nid.szTip[:], tip)
	if showBalloon {
		nid.uFlags |= nifInfo
		copyUTF16(nid.szInfoTitle[:], balloonTitle)
		copyUTF16(nid.szInfo[:], balloonBody)
		nid.dwInfoFlags = 1 // NIIF_INFO
	}
	_, _, _ = procShellNotifyIconW.Call(nimModify, uintptr(unsafe.Pointer(&nid)))
}

func NotifyTrayUpdated() {
	if trayHwnd != 0 {
		_, _, _ = procPostMessageW.Call(trayHwnd, wmRefreshTray, 0, 0)
	}
}

func ShowTrayBalloon(title, body string) {
	if trayHwnd == 0 {
		return
	}
	balloonMu.Lock()
	pendingBalloonTitle = title
	pendingBalloonBody = body
	balloonMu.Unlock()
	_, _, _ = procPostMessageW.Call(trayHwnd, wmShowBalloon, 0, 0)
}

func (s *BridgeServer) GetConfig() Config {
	return s.cfgStore.Get()
}

func showContextMenu(hwnd uintptr) {
	menu, _, _ := procCreatePopupMenu.Call()
	if menu == 0 {
		return
	}
	defer procDestroyMenu.Call(menu)

	cfg := trayBridge.GetConfig()
	st := trayBridge.BuildStatus("")
	ips := getLocalLanIPs()
	ipStr := "127.0.0.1"
	if len(ips) > 0 {
		ipStr = ips[0]
	}
	addItem := func(flags uintptr, id uintptr, label string) {
		p, _ := syscall.UTF16PtrFromString(label)
		_, _, _ = procAppendMenuW.Call(menu, flags, id, uintptr(unsafe.Pointer(p)))
	}
	addItem(mfString|mfGrayed, 0, fmt.Sprintf("Band 9 PC Bridge v%s", AppVersion))
	addItem(mfString|mfGrayed, 0, fmt.Sprintf("IP: %s:%d  |  PIN: %s", ipStr, cfg.Port, cfg.Pin))
	micLbl := fmt.Sprintf("Microfones: %d/%d em uso", st.ActiveMicCount, st.TotalMicCount)
	if st.ActiveApp != "" {
		micLbl = fmt.Sprintf("Mic em uso: %s (%d/%d)", st.ActiveApp, st.ActiveMicCount, st.TotalMicCount)
	}
	addItem(mfString|mfGrayed, 0, micLbl)
	allowedCnt := len(cfg.NotifyAllowedApps)
	notifState := "aguardando celular"
	if trayBridge.notifyHub != nil && trayBridge.notifyHub.ClientCount() > 0 {
		notifState = "celular conectado ✓"
	}
	addItem(mfString|mfGrayed, 0, fmt.Sprintf("Notificações PC: %d app(s) · %s", allowedCnt, notifState))
	addItem(mfSeparator, 0, "")
	addItem(mfString, cmdOpenDashboard, "Abrir painel local (QR, PIN e Apps)")
	if st.EffectiveMuted {
		addItem(mfString, cmdToggleMute, "Ativar Microfone (Desmutar)")
	} else {
		addItem(mfString, cmdToggleMute, "Mutar Microfone agora")
	}
	startupFlags := uintptr(mfString)
	if IsAutostartEnabled() {
		startupFlags |= mfChecked
	}
	addItem(startupFlags, cmdToggleStartup, "Iniciar com o Windows")
	addItem(mfString, cmdRegenPin, "Gerar novo PIN")
	if trayBridge.updater != nil {
		ust := trayBridge.updater.State()
		switch ust.Status {
		case "available":
			addItem(mfString, cmdInstallUpdate, fmt.Sprintf("Atualizar agora (v%s) ↑", ust.LatestVersion))
		case "checking":
			addItem(mfString|mfGrayed, 0, "Verificando atualizações...")
		case "downloading", "installing":
			addItem(mfString|mfGrayed, 0, "Baixando atualização...")
		default:
			addItem(mfString, cmdCheckUpdate, "Verificar atualizações")
		}
	}
	addItem(mfSeparator, 0, "")
	addItem(mfString, cmdQuit, "Sair")

	var pt point
	_, _, _ = procGetCursorPos.Call(uintptr(unsafe.Pointer(&pt)))
	_, _, _ = procSetForegroundWindow.Call(hwnd)
	_, _, _ = procTrackPopupMenu.Call(menu, tpmRightButton|tpmBottomAlign, uintptr(pt.x), uintptr(pt.y), 0, hwnd, 0)
}

func trayWndProc(hwnd uintptr, msg uint32, wParam, lParam uintptr) uintptr {
	switch msg {
	case wmTrayIcon:
		switch uint32(lParam) {
		case wmRButtonUp:
			showContextMenu(hwnd)
		case wmLButtonUp:
			cfg := trayBridge.GetConfig()
			openURL(fmt.Sprintf("http://127.0.0.1:%d/", cfg.Port))
		}
		return 0
	case wmRefreshTray:
		refreshTrayIcon(false, "", "")
		return 0
	case wmShowBalloon:
		balloonMu.Lock()
		t, b := pendingBalloonTitle, pendingBalloonBody
		balloonMu.Unlock()
		refreshTrayIcon(true, t, b)
		return 0
	case wmCommand:
		switch uint32(wParam & 0xFFFF) {
		case cmdOpenDashboard:
			cfg := trayBridge.GetConfig()
			openURL(fmt.Sprintf("http://127.0.0.1:%d/", cfg.Port))
		case cmdToggleMute:
			_, _ = trayBridge.audio.ToggleMicMuted()
			refreshTrayIcon(false, "", "")
		case cmdToggleStartup:
			if exe, err := os.Executable(); err == nil {
				_ = SetAutostartEnabled(!IsAutostartEnabled(), exe)
			}
		case cmdRegenPin:
			newPin := trayBridge.cfgStore.RegeneratePin()
			refreshTrayIcon(true, "Novo PIN gerado", fmt.Sprintf("PIN atualizado: %s", newPin))
		case cmdCheckUpdate:
			if trayBridge.updater != nil {
				go func() {
					_, _ = trayBridge.updater.CheckNow(true)
				}()
			}
		case cmdInstallUpdate:
			if trayBridge.updater != nil {
				go func() {
					_ = trayBridge.updater.InstallUpdate()
				}()
			}
		case cmdQuit:
			_, _, _ = procDestroyWindow.Call(hwnd)
		}
		return 0
	case wmDestroy:
		var nid notifyIconDataW
		nid.cbSize = uint32(unsafe.Sizeof(nid))
		nid.hWnd = hwnd
		nid.uID = 1
		_, _, _ = procShellNotifyIconW.Call(nimDelete, uintptr(unsafe.Pointer(&nid)))
		_, _, _ = procPostQuitMessage.Call(0)
		return 0
	}
	ret, _, _ := procDefWindowProcW.Call(hwnd, uintptr(msg), wParam, lParam)
	return ret
}

func RunTrayLoop(bridge *BridgeServer) error {
	runtime.LockOSThread()
	defer runtime.UnlockOSThread()

	trayBridge = bridge
	trayIconLive = createChronoIcon(false)
	trayIconMuted = createChronoIcon(true)
	defer func() {
		_, _, _ = procDestroyIcon.Call(trayIconLive)
		_, _, _ = procDestroyIcon.Call(trayIconMuted)
	}()

	hInst, _, _ := procGetModuleHandleW.Call(0)
	clsName, _ := syscall.UTF16PtrFromString("Band9PcBridgeTrayWnd")
	wc := wndClassExW{
		cbSize:        uint32(unsafe.Sizeof(wndClassExW{})),
		lpfnWndProc:   syscall.NewCallback(trayWndProc),
		hInstance:     hInst,
		lpszClassName: clsName,
	}
	_, _, _ = procRegisterClassExW.Call(uintptr(unsafe.Pointer(&wc)))

	hwnd, _, err := procCreateWindowExW.Call(
		0, uintptr(unsafe.Pointer(clsName)), uintptr(unsafe.Pointer(clsName)),
		0, 0, 0, 0, 0, 0, 0, hInst, 0,
	)
	if hwnd == 0 {
		return fmt.Errorf("CreateWindowExW failed: %v", err)
	}
	trayHwnd = hwnd

	cfg := bridge.GetConfig()
	ips := getLocalLanIPs()
	ipStr := "127.0.0.1"
	if len(ips) > 0 {
		ipStr = ips[0]
	}
	var nid notifyIconDataW
	nid.cbSize = uint32(unsafe.Sizeof(nid))
	nid.hWnd = hwnd
	nid.uID = 1
	nid.uFlags = nifMessage | nifIcon | nifTip | nifInfo
	nid.uCallbackMessage = wmTrayIcon
	nid.hIcon = trayIconLive
	copyUTF16(nid.szTip[:], fmt.Sprintf("Band 9 PC Bridge · PIN %s", cfg.Pin))
	copyUTF16(nid.szInfoTitle[:], "Band 9 PC Bridge ativo")
	copyUTF16(nid.szInfo[:], fmt.Sprintf("IP: %s:%d · PIN: %s (clique no ícone para abrir)", ipStr, cfg.Port, cfg.Pin))
	nid.dwInfoFlags = 1
	_, _, _ = procShellNotifyIconW.Call(nimAdd, uintptr(unsafe.Pointer(&nid)))

	var m winMsg
	for {
		r, _, _ := procGetMessageW.Call(uintptr(unsafe.Pointer(&m)), 0, 0, 0)
		if int32(r) <= 0 {
			break
		}
		_, _, _ = procTranslateMessage.Call(uintptr(unsafe.Pointer(&m)))
		_, _, _ = procDispatchMessageW.Call(uintptr(unsafe.Pointer(&m)))
	}
	return nil
}
