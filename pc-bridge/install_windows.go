//go:build windows

package main

import (
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"strings"
	"syscall"
	"unsafe"
)

// Pure-Go Windows per-user installation integration:
// - Custom .ico icon file in %LOCALAPPDATA%\Band9PcBridge\band9-pc-bridge.ico
// - Start Menu shortcut + Desktop shortcut created via Win32 COM IShellLinkW/IPersistFile
//   (no PowerShell subprocesses, no console flash, OneDrive Desktop aware via SHGetKnownFolderPath)
// - Per-user "Installed Apps" entry in HKCU\Software\Microsoft\Windows\CurrentVersion\Uninstall\Band9PcBridge
// - Clean --uninstall support (zero administrator privileges required)

var (
	procCoTaskMemFree        = modOle32.NewProc("CoTaskMemFree")
	procSHGetKnownFolderPath = modShell32.NewProc("SHGetKnownFolderPath")
	procRegCreateKeyExW      = modAdvapi32.NewProc("RegCreateKeyExW")
	procRegDeleteTreeW       = modAdvapi32.NewProc("RegDeleteTreeW")
	procRegDeleteKeyW        = modAdvapi32.NewProc("RegDeleteKeyW")
	procMessageBoxW          = modUser32.NewProc("MessageBoxW")
)

var (
	// CLSID_ShellLink = {00021401-0000-0000-C000-000000000046}
	clsidShellLink = winGUID{0x00021401, 0x0000, 0x0000, [8]byte{0xC0, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x46}}
	// IID_IShellLinkW = {000214F9-0000-0000-C000-000000000046}
	iidIShellLinkW = winGUID{0x000214F9, 0x0000, 0x0000, [8]byte{0xC0, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x46}}
	// IID_IPersistFile = {0000010B-0000-0000-C000-000000000046}
	iidIPersistFile = winGUID{0x0000010B, 0x0000, 0x0000, [8]byte{0xC0, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x46}}

	// FOLDERID_Desktop = {B4BFCC3A-DB2C-424C-B029-7FE99A87C641}
	folderIDDesktop = winGUID{0xB4BFCC3A, 0xDB2C, 0x424C, [8]byte{0xB0, 0x29, 0x7F, 0xE9, 0x9A, 0x87, 0xC6, 0x41}}
	// FOLDERID_Programs (Start Menu Programs) = {A77F5D77-2E2B-44C3-A6A2-ABA601054A51}
	folderIDPrograms = winGUID{0xA77F5D77, 0x2E2B, 0x44C3, [8]byte{0xA6, 0xA2, 0xAB, 0xA6, 0x01, 0x05, 0x4A, 0x51}}
)

const (
	uninstallKeyPath = `Software\Microsoft\Windows\CurrentVersion\Uninstall\Band9PcBridge`
	shortcutFileName = "Band 9 PC Bridge.lnk"
	regDword         = 4
	keyWrite         = 0x20006
	mbOk             = 0x00000000
	mbYesNo          = 0x00000004
	mbIconQuestion   = 0x00000020
	mbIconInfo       = 0x00000040
	idYes            = 6
	createNoWindow   = 0x08000000
	coinitApartment  = 0x2 // COINIT_APARTMENTTHREADED (required by Shell COM objects like IShellLinkW)
)

func knownFolderPath(id *winGUID, fallback string) string {
	var ptr *uint16
	hr, _, _ := procSHGetKnownFolderPath.Call(
		uintptr(unsafe.Pointer(id)),
		0,
		0,
		uintptr(unsafe.Pointer(&ptr)),
	)
	if hr == 0 && ptr != nil {
		defer procCoTaskMemFree.Call(uintptr(unsafe.Pointer(ptr)))
		p := utf16PtrToString(ptr)
		if p != "" {
			return p
		}
	}
	return fallback
}

func utf16PtrToString(ptr *uint16) string {
	if ptr == nil {
		return ""
	}
	var buf []uint16
	for i := uintptr(0); i < 32768; i++ {
		ch := *(*uint16)(unsafe.Pointer(uintptr(unsafe.Pointer(ptr)) + i*2))
		if ch == 0 {
			break
		}
		buf = append(buf, ch)
	}
	return syscall.UTF16ToString(buf)
}

func startMenuShortcutPath() string {
	fallback := ""
	if appData := os.Getenv("APPDATA"); appData != "" {
		fallback = filepath.Join(appData, "Microsoft", "Windows", "Start Menu", "Programs")
	}
	dir := knownFolderPath(&folderIDPrograms, fallback)
	if dir == "" {
		return ""
	}
	return filepath.Join(dir, shortcutFileName)
}

func desktopShortcutPath() string {
	fallback := ""
	if home := os.Getenv("USERPROFILE"); home != "" {
		fallback = filepath.Join(home, "Desktop")
	}
	dir := knownFolderPath(&folderIDDesktop, fallback)
	if dir == "" {
		return ""
	}
	return filepath.Join(dir, shortcutFileName)
}

func canonicalIconPath(exePath string) string {
	return filepath.Join(filepath.Dir(exePath), "band9-pc-bridge.ico")
}

// CreateWindowsShortcut writes a standard .lnk file using Win32 COM IShellLinkW + IPersistFile.
func CreateWindowsShortcut(lnkPath, targetExe, workDir, iconPath, description string) error {
	if lnkPath == "" || targetExe == "" {
		return fmt.Errorf("shortcut path and target required")
	}
	if err := os.MkdirAll(filepath.Dir(lnkPath), 0o755); err != nil {
		return err
	}

	runtime.LockOSThread()
	defer runtime.UnlockOSThread()

	hrInit, _, _ := procCoInitializeEx.Call(0, coinitApartment)
	if hrInit == 0 || hrInit == 1 {
		defer procCoUninitialize.Call()
	}

	var sl *comObj
	hr, _, _ := procCoCreateInstance.Call(
		uintptr(unsafe.Pointer(&clsidShellLink)),
		0,
		clsctxAll,
		uintptr(unsafe.Pointer(&iidIShellLinkW)),
		uintptr(unsafe.Pointer(&sl)),
	)
	if int32(hr) < 0 || sl == nil {
		return fmt.Errorf("CoCreateInstance(IShellLinkW) failed: 0x%08x", uint32(hr))
	}
	defer comRelease(sl)

	// IShellLinkW::SetPath (vtable 20)
	targetU16, _ := syscall.UTF16PtrFromString(targetExe)
	hr, _, _ = syscall.SyscallN(sl.vtbl[20], uintptr(unsafe.Pointer(sl)), uintptr(unsafe.Pointer(targetU16)))
	if int32(hr) < 0 {
		return fmt.Errorf("IShellLinkW::SetPath failed: 0x%08x", uint32(hr))
	}

	// IShellLinkW::SetWorkingDirectory (vtable 9)
	if workDir != "" {
		wdU16, _ := syscall.UTF16PtrFromString(workDir)
		_, _, _ = syscall.SyscallN(sl.vtbl[9], uintptr(unsafe.Pointer(sl)), uintptr(unsafe.Pointer(wdU16)))
	}

	// IShellLinkW::SetDescription (vtable 7)
	if description != "" {
		descU16, _ := syscall.UTF16PtrFromString(description)
		_, _, _ = syscall.SyscallN(sl.vtbl[7], uintptr(unsafe.Pointer(sl)), uintptr(unsafe.Pointer(descU16)))
	}

	// IShellLinkW::SetIconLocation (vtable 17)
	if iconPath != "" {
		icoU16, _ := syscall.UTF16PtrFromString(iconPath)
		_, _, _ = syscall.SyscallN(sl.vtbl[17], uintptr(unsafe.Pointer(sl)), uintptr(unsafe.Pointer(icoU16)), 0)
	}

	// QueryInterface(IID_IPersistFile) (vtable 0)
	var pf *comObj
	hr, _, _ = syscall.SyscallN(
		sl.vtbl[0],
		uintptr(unsafe.Pointer(sl)),
		uintptr(unsafe.Pointer(&iidIPersistFile)),
		uintptr(unsafe.Pointer(&pf)),
	)
	if int32(hr) < 0 || pf == nil {
		return fmt.Errorf("QueryInterface(IPersistFile) failed: 0x%08x", uint32(hr))
	}
	defer comRelease(pf)

	// IPersistFile::Save (vtable 6)
	lnkU16, _ := syscall.UTF16PtrFromString(lnkPath)
	hr, _, _ = syscall.SyscallN(pf.vtbl[6], uintptr(unsafe.Pointer(pf)), uintptr(unsafe.Pointer(lnkU16)), 1)
	if int32(hr) < 0 {
		return fmt.Errorf("IPersistFile::Save failed: 0x%08x", uint32(hr))
	}
	return nil
}

func regSetSZ(hKey uintptr, name, value string) {
	nU16, _ := syscall.UTF16PtrFromString(name)
	vU16, _ := syscall.UTF16FromString(value)
	_, _, _ = procRegSetValueExW.Call(
		hKey,
		uintptr(unsafe.Pointer(nU16)),
		0,
		regSz,
		uintptr(unsafe.Pointer(&vU16[0])),
		uintptr(len(vU16)*2),
	)
}

func regSetDWORD(hKey uintptr, name string, value uint32) {
	nU16, _ := syscall.UTF16PtrFromString(name)
	v := value
	_, _, _ = procRegSetValueExW.Call(
		hKey,
		uintptr(unsafe.Pointer(nU16)),
		0,
		regDword,
		uintptr(unsafe.Pointer(&v)),
		4,
	)
}

func registerUninstallEntry(exePath, iconPath string) error {
	sub, _ := syscall.UTF16PtrFromString(uninstallKeyPath)
	var hKey uintptr
	var disp uint32
	r, _, _ := procRegCreateKeyExW.Call(
		hkeyCurrentUser,
		uintptr(unsafe.Pointer(sub)),
		0,
		0,
		0,
		keyWrite,
		0,
		uintptr(unsafe.Pointer(&hKey)),
		uintptr(unsafe.Pointer(&disp)),
	)
	if r != 0 {
		return fmt.Errorf("RegCreateKeyExW failed: %d", r)
	}
	defer procRegCloseKey.Call(hKey)

	sizeKB := uint32(6000)
	if fi, err := os.Stat(exePath); err == nil && fi.Size() > 0 {
		sizeKB = uint32((fi.Size() + 1023) / 1024)
	}

	regSetSZ(hKey, "DisplayName", "Band 9 PC Bridge")
	regSetSZ(hKey, "DisplayVersion", AppVersion)
	regSetSZ(hKey, "Publisher", "Band 9 Companion")
	regSetSZ(hKey, "InstallLocation", filepath.Dir(exePath))
	regSetSZ(hKey, "DisplayIcon", iconPath)
	regSetSZ(hKey, "UninstallString", fmt.Sprintf("\"%s\" --uninstall", exePath))
	regSetSZ(hKey, "QuietUninstallString", fmt.Sprintf("\"%s\" --uninstall --quiet", exePath))
	regSetSZ(hKey, "URLInfoAbout", "https://github.com/pimentelleo/band9-custom-watchfaces")
	regSetDWORD(hKey, "EstimatedSize", sizeKB)
	regSetDWORD(hKey, "NoModify", 1)
	regSetDWORD(hKey, "NoRepair", 1)
	return nil
}

func unregisterUninstallEntry() {
	sub, _ := syscall.UTF16PtrFromString(uninstallKeyPath)
	r, _, _ := procRegDeleteTreeW.Call(hkeyCurrentUser, uintptr(unsafe.Pointer(sub)))
	if r != 0 {
		_, _, _ = procRegDeleteKeyW.Call(hkeyCurrentUser, uintptr(unsafe.Pointer(sub)))
	}
}

// EnsureUserInstallations creates/updates the custom .ico, Start Menu shortcut, Desktop shortcut,
// and HKCU "Installed Apps" registration whenever running from the canonical user-data install.
func EnsureUserInstallations(cfgStore *ConfigStore, exePath string) {
	if exePath == "" {
		var err error
		exePath, err = os.Executable()
		if err != nil || exePath == "" {
			return
		}
	}
	exeAbs, _ := filepath.Abs(exePath)
	installDir := filepath.Dir(exeAbs)
	icoPath := canonicalIconPath(exeAbs)
	_ = WriteAppIconICO(icoPath)

	desc := "Controle de Microfone e Volume do PC via Xiaomi Smart Band 9 Active"
	if sm := startMenuShortcutPath(); sm != "" {
		_ = CreateWindowsShortcut(sm, exeAbs, installDir, icoPath, desc)
	}

	if dt := desktopShortcutPath(); dt != "" {
		_, existsErr := os.Stat(dt)
		alreadyExists := existsErr == nil
		needsInitial := cfgStore == nil || !cfgStore.Get().DesktopShortcutCreated
		if alreadyExists || needsInitial {
			if err := CreateWindowsShortcut(dt, exeAbs, installDir, icoPath, desc); err == nil && cfgStore != nil && needsInitial {
				cfgStore.MarkDesktopShortcutCreated()
			}
		}
	}

	_ = registerUninstallEntry(exeAbs, icoPath)
}

func messageBox(title, text string, flags uintptr) uintptr {
	tU16, _ := syscall.UTF16PtrFromString(title)
	bU16, _ := syscall.UTF16PtrFromString(text)
	r, _, _ := procMessageBoxW.Call(0, uintptr(unsafe.Pointer(bU16)), uintptr(unsafe.Pointer(tU16)), flags)
	return r
}

// RunUninstall removes Band 9 PC Bridge cleanly from the current user's profile:
// running process, Autostart registry entry, Start Menu & Desktop shortcuts,
// Windows "Installed Apps" entry, config data, and %LOCALAPPDATA%\Band9PcBridge.
func RunUninstall(quiet bool) error {
	if !quiet {
		ans := messageBox(
			"Desinstalar Band 9 PC Bridge",
			"Deseja remover o Band 9 PC Bridge deste usuário?\n\nSerão removidos o executável, os atalhos (Menu Iniciar e Área de Trabalho), a inicialização com o Windows e as configurações.",
			mbYesNo|mbIconQuestion,
		)
		if ans != idYes {
			return nil
		}
	}

	stopPreviousInstances()
	_ = SetAutostartEnabled(false, "")
	unregisterUninstallEntry()

	if sm := startMenuShortcutPath(); sm != "" {
		_ = os.Remove(sm)
	}
	if dt := desktopShortcutPath(); dt != "" {
		_ = os.Remove(dt)
	}

	// Remove config folder (%APPDATA%\Band9PcBridge)
	if cfgDir, err := os.UserConfigDir(); err == nil && cfgDir != "" {
		_ = os.RemoveAll(filepath.Join(cfgDir, "Band9PcBridge"))
	}

	// Remove canonical install directory (%LOCALAPPDATA%\Band9PcBridge) after this process exits
	if canon := canonicalInstallPath(); canon != "" {
		installDir := filepath.Dir(canon)
		if strings.HasSuffix(strings.ToLower(installDir), strings.ToLower("Band9PcBridge")) {
			_ = os.Remove(canonicalIconPath(canon))
			cmd := exec.Command("cmd.exe", "/C", fmt.Sprintf(`ping 127.0.0.1 -n 2 >nul & rmdir /S /Q "%s"`, installDir))
			cmd.SysProcAttr = &syscall.SysProcAttr{CreationFlags: createNoWindow}
			_ = cmd.Start()
		}
	}

	if !quiet {
		messageBox(
			"Band 9 PC Bridge",
			"Band 9 PC Bridge foi desinstalado com sucesso.",
			mbOk|mbIconInfo,
		)
	}
	return nil
}
