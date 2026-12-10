//go:build windows

package main

import (
	"fmt"
	"math"
	"path/filepath"
	"runtime"
	"strings"
	"sync"
	"syscall"
	"unsafe"
)

// Pure-Go Windows Core Audio (WASAPI) + Win32 Media Keys + Autostart Registry.
// Zero CGO, zero external dependencies — cross-compiles cleanly from Linux CI!

var (
	modOle32    = syscall.NewLazyDLL("ole32.dll")
	modUser32   = syscall.NewLazyDLL("user32.dll")
	modAdvapi32 = syscall.NewLazyDLL("advapi32.dll")

	procCoInitializeEx   = modOle32.NewProc("CoInitializeEx")
	procCoUninitialize   = modOle32.NewProc("CoUninitialize")
	procCoCreateInstance = modOle32.NewProc("CoCreateInstance")
	procKeybdEvent       = modUser32.NewProc("keybd_event")

	procRegOpenKeyExW    = modAdvapi32.NewProc("RegOpenKeyExW")
	procRegQueryValueExW = modAdvapi32.NewProc("RegQueryValueExW")
	procRegSetValueExW   = modAdvapi32.NewProc("RegSetValueExW")
	procRegDeleteValueW  = modAdvapi32.NewProc("RegDeleteValueW")
	procRegCloseKey      = modAdvapi32.NewProc("RegCloseKey")
)

type winGUID struct {
	Data1 uint32
	Data2 uint16
	Data3 uint16
	Data4 [8]byte
}

var (
	// CLSID_MMDeviceEnumerator = {BCDE0395-E52F-467C-8E3D-C4579291692E}
	clsidMMDeviceEnumerator = winGUID{0xBCDE0395, 0xE52F, 0x467C, [8]byte{0x8E, 0x3D, 0xC4, 0x57, 0x92, 0x91, 0x69, 0x2E}}
	// IID_IMMDeviceEnumerator  = {A95664D2-9614-4F35-A746-DE8DB63617E6}
	iidIMMDeviceEnumerator = winGUID{0xA95664D2, 0x9614, 0x4F35, [8]byte{0xA7, 0x46, 0xDE, 0x8D, 0xB6, 0x36, 0x17, 0xE6}}
	// IID_IAudioEndpointVolume = {5CDF2C82-841E-4546-9722-0CF74078229A}
	iidIAudioEndpointVolume = winGUID{0x5CDF2C82, 0x841E, 0x4546, [8]byte{0x97, 0x22, 0x0C, 0xF7, 0x40, 0x78, 0x22, 0x9A}}
	// IID_IAudioSessionManager2 = {77AA99A0-1BD6-484F-8BC7-2C654C9A9B6F}
	iidIAudioSessionManager2 = winGUID{0x77AA99A0, 0x1BD6, 0x484F, [8]byte{0x8B, 0xC7, 0x2C, 0x65, 0x4C, 0x9A, 0x9B, 0x6F}}
	// IID_IAudioSessionControl2 = {BFB7FF88-7239-4FC9-8FA2-07C950BE9C6D}
	iidIAudioSessionControl2 = winGUID{0xBFB7FF88, 0x7239, 0x4FC9, [8]byte{0x8F, 0xA2, 0x07, 0xC9, 0x50, 0xBE, 0x9C, 0x6D}}
)

var (
	procOpenProcess                = modKernel32.NewProc("OpenProcess")
	procCloseHandle                = modKernel32.NewProc("CloseHandle")
	procQueryFullProcessImageNameW = modKernel32.NewProc("QueryFullProcessImageNameW")
)

const (
	clsctxAll                      = 23
	coinitMulti                    = 0x0 // COINIT_MULTITHREADED
	deviceStateActive              = 0x00000001
	sessionStateActive             = 1
	processQueryLimitedInformation = 0x1000
	eRender                        = 0 // Speakers / Headphones
	eCapture                       = 1 // Microphone
	eConsole                       = 0
	eCommunications                = 2
	vkMediaNextTrack               = 0xB0
	vkMediaPrevTrack               = 0xB1
	vkMediaStop                    = 0xB2
	vkMediaPlayPause               = 0xB3
	keyeventfKeyUp                 = 0x0002
)

type MicSnapshot struct {
	Muted          bool
	InUse          bool
	ActiveApp      string // Friendly name of active call app (e.g. "Teams", "Discord", "Zoom", "Meet/Web")
	ActiveMicCount int
	TotalMicCount  int
}

type comObj struct {
	vtbl *[32]uintptr
}

func comRelease(obj *comObj) {
	if obj != nil && obj.vtbl != nil {
		_, _, _ = syscall.SyscallN(obj.vtbl[2], uintptr(unsafe.Pointer(obj)))
	}
}

type AudioController interface {
	InspectMics() (MicSnapshot, error)
	GetMicMuted() (bool, error)
	SetMicMuted(muted bool) error
	ToggleMicMuted() (bool, error)
	GetMasterVolume() (int, error)
	SetMasterVolume(percent int) error
	SendMediaKey(action string) error
}

type WindowsAudioController struct {
	mu sync.Mutex
}

func NewAudioController() AudioController {
	return &WindowsAudioController{}
}

func withEndpointVolume(flow uint32, role uint32, fn func(vol *comObj) error) error {
	runtime.LockOSThread()
	defer runtime.UnlockOSThread()

	hrInit, _, _ := procCoInitializeEx.Call(0, coinitMulti)
	shouldUninit := hrInit == 0 || hrInit == 1
	if shouldUninit {
		defer procCoUninitialize.Call()
	}

	var enumerator *comObj
	hr, _, _ := procCoCreateInstance.Call(
		uintptr(unsafe.Pointer(&clsidMMDeviceEnumerator)),
		0,
		clsctxAll,
		uintptr(unsafe.Pointer(&iidIMMDeviceEnumerator)),
		uintptr(unsafe.Pointer(&enumerator)),
	)
	if int32(hr) < 0 || enumerator == nil {
		return fmt.Errorf("CoCreateInstance(MMDeviceEnumerator) failed: 0x%08x", uint32(hr))
	}
	defer comRelease(enumerator)

	// IMMDeviceEnumerator::GetDefaultAudioEndpoint is vtable index 4
	var device *comObj
	hr, _, _ = syscall.SyscallN(
		enumerator.vtbl[4],
		uintptr(unsafe.Pointer(enumerator)),
		uintptr(flow),
		uintptr(role),
		uintptr(unsafe.Pointer(&device)),
	)
	if int32(hr) < 0 || device == nil {
		if role != eConsole {
			hr, _, _ = syscall.SyscallN(
				enumerator.vtbl[4],
				uintptr(unsafe.Pointer(enumerator)),
				uintptr(flow),
				uintptr(eConsole),
				uintptr(unsafe.Pointer(&device)),
			)
		}
		if int32(hr) < 0 || device == nil {
			return fmt.Errorf("GetDefaultAudioEndpoint(flow=%d) failed: 0x%08x", flow, uint32(hr))
		}
	}
	defer comRelease(device)

	// IMMDevice::Activate is vtable index 3
	var epVol *comObj
	hr, _, _ = syscall.SyscallN(
		device.vtbl[3],
		uintptr(unsafe.Pointer(device)),
		uintptr(unsafe.Pointer(&iidIAudioEndpointVolume)),
		clsctxAll,
		0,
		uintptr(unsafe.Pointer(&epVol)),
	)
	if int32(hr) < 0 || epVol == nil {
		return fmt.Errorf("IMMDevice::Activate(IAudioEndpointVolume) failed: 0x%08x", uint32(hr))
	}
	defer comRelease(epVol)

	return fn(epVol)
}

func processExeBaseName(pid uint32) string {
	if pid == 0 {
		return ""
	}
	h, _, _ := procOpenProcess.Call(processQueryLimitedInformation, 0, uintptr(pid))
	if h == 0 {
		return ""
	}
	defer procCloseHandle.Call(h)
	buf := make([]uint16, 512)
	size := uint32(len(buf))
	r, _, _ := procQueryFullProcessImageNameW.Call(h, 0, uintptr(unsafe.Pointer(&buf[0])), uintptr(unsafe.Pointer(&size)))
	if r == 0 || size == 0 {
		return ""
	}
	full := syscall.UTF16ToString(buf[:size])
	return strings.ToLower(filepath.Base(full))
}

// classifyCaptureProcess filters out OS background/driver/virtual-mic helpers (rundll32,
// audiodg, NVIDIA Broadcast, Voicemeeter) and returns a friendly app label for real apps.
func classifyCaptureProcess(exeName string) (friendly string, isCallApp bool, ignore bool) {
	switch exeName {
	case "", "svchost.exe", "audiodg.exe", "rundll32.exe", "dwm.exe", "explorer.exe",
		"searchhost.exe", "shellexperiencehost.exe", "voiceaccess.exe",
		"nvidia broadcast.exe", "nvidia broadcast ui.exe", "nvcontainer.exe",
		"krisp.exe", "voicemeeter.exe", "voicemeeterpro.exe", "voicemeeter8.exe",
		"elgatowavelink.exe", "steelseriesgg.exe", "sonar.exe", "rtxvoice.exe":
		return "", false, true
	case "ms-teams.exe", "teams.exe":
		return "Teams", true, false
	case "discord.exe", "discordptb.exe", "discordcanary.exe":
		return "Discord", true, false
	case "zoom.exe", "cphost.exe":
		return "Zoom", true, false
	case "slack.exe":
		return "Slack", true, false
	case "whatsapp.exe":
		return "WhatsApp", true, false
	case "webex.exe", "ciscocollabhost.exe":
		return "Webex", true, false
	case "msedge.exe", "chrome.exe", "firefox.exe", "brave.exe", "opera.exe", "vivaldi.exe":
		return "Navegador", true, false
	case "obs64.exe", "obs32.exe":
		return "OBS", true, false
	default:
		base := strings.TrimSuffix(exeName, ".exe")
		if len(base) > 0 {
			base = strings.ToUpper(base[:1]) + base[1:]
		}
		return base, false, false
	}
}

// inspectDeviceCaptureApp checks if a capture endpoint has an active real-app session.
// Returns (friendlyApp, isKnownCallApp, hasAnyNonIgnoredActiveApp).
func inspectDeviceCaptureApp(dev *comObj) (string, bool, bool) {
	var mgr *comObj
	hr, _, _ := syscall.SyscallN(
		dev.vtbl[3], // IMMDevice::Activate
		uintptr(unsafe.Pointer(dev)),
		uintptr(unsafe.Pointer(&iidIAudioSessionManager2)),
		clsctxAll,
		0,
		uintptr(unsafe.Pointer(&mgr)),
	)
	if int32(hr) < 0 || mgr == nil {
		return "", false, false
	}
	defer comRelease(mgr)

	var sessEnum *comObj
	hr, _, _ = syscall.SyscallN(
		mgr.vtbl[5], // IAudioSessionManager2::GetSessionEnumerator
		uintptr(unsafe.Pointer(mgr)),
		uintptr(unsafe.Pointer(&sessEnum)),
	)
	if int32(hr) < 0 || sessEnum == nil {
		return "", false, false
	}
	defer comRelease(sessEnum)

	var count int32
	hr, _, _ = syscall.SyscallN(sessEnum.vtbl[3], uintptr(unsafe.Pointer(sessEnum)), uintptr(unsafe.Pointer(&count)))
	if int32(hr) < 0 || count <= 0 {
		return "", false, false
	}
	bestApp := ""
	bestIsCall := false
	hasAny := false
	for i := int32(0); i < count; i++ {
		var ctrl *comObj
		hr, _, _ = syscall.SyscallN(sessEnum.vtbl[4], uintptr(unsafe.Pointer(sessEnum)), uintptr(i), uintptr(unsafe.Pointer(&ctrl)))
		if int32(hr) < 0 || ctrl == nil {
			continue
		}
		var st uint32
		hr, _, _ = syscall.SyscallN(ctrl.vtbl[3], uintptr(unsafe.Pointer(ctrl)), uintptr(unsafe.Pointer(&st)))
		if int32(hr) >= 0 && st == sessionStateActive {
			var ctrl2 *comObj
			hr2, _, _ := syscall.SyscallN(ctrl.vtbl[0], uintptr(unsafe.Pointer(ctrl)), uintptr(unsafe.Pointer(&iidIAudioSessionControl2)), uintptr(unsafe.Pointer(&ctrl2)))
			if int32(hr2) >= 0 && ctrl2 != nil {
				var pid uint32
				_, _, _ = syscall.SyscallN(ctrl2.vtbl[14], uintptr(unsafe.Pointer(ctrl2)), uintptr(unsafe.Pointer(&pid)))
				isSys, _, _ := syscall.SyscallN(ctrl2.vtbl[15], uintptr(unsafe.Pointer(ctrl2)))
				comRelease(ctrl2)
				if isSys != 0 { // S_FALSE (1) = NOT system sounds
					exe := processExeBaseName(pid)
					friendly, isCall, ignore := classifyCaptureProcess(exe)
					if !ignore {
						hasAny = true
						if isCall || !bestIsCall {
							bestApp = friendly
							bestIsCall = isCall
						}
					}
				}
			}
		}
		comRelease(ctrl)
	}
	return bestApp, bestIsCall, hasAny
}

func withAllCaptureDevices(fn func(devices []*comObj) error) error {
	runtime.LockOSThread()
	defer runtime.UnlockOSThread()

	hrInit, _, _ := procCoInitializeEx.Call(0, coinitMulti)
	if hrInit == 0 || hrInit == 1 {
		defer procCoUninitialize.Call()
	}

	var enumerator *comObj
	hr, _, _ := procCoCreateInstance.Call(
		uintptr(unsafe.Pointer(&clsidMMDeviceEnumerator)),
		0,
		clsctxAll,
		uintptr(unsafe.Pointer(&iidIMMDeviceEnumerator)),
		uintptr(unsafe.Pointer(&enumerator)),
	)
	if int32(hr) < 0 || enumerator == nil {
		return fmt.Errorf("CoCreateInstance(MMDeviceEnumerator) failed: 0x%08x", uint32(hr))
	}
	defer comRelease(enumerator)

	// IMMDeviceEnumerator::EnumAudioEndpoints is vtable index 3
	var coll *comObj
	hr, _, _ = syscall.SyscallN(
		enumerator.vtbl[3],
		uintptr(unsafe.Pointer(enumerator)),
		uintptr(eCapture),
		uintptr(deviceStateActive),
		uintptr(unsafe.Pointer(&coll)),
	)
	if int32(hr) < 0 || coll == nil {
		return fmt.Errorf("EnumAudioEndpoints(eCapture) failed: 0x%08x", uint32(hr))
	}
	defer comRelease(coll)

	var count uint32
	hr, _, _ = syscall.SyscallN(coll.vtbl[3], uintptr(unsafe.Pointer(coll)), uintptr(unsafe.Pointer(&count)))
	if int32(hr) < 0 {
		return fmt.Errorf("IMMDeviceCollection::GetCount failed: 0x%08x", uint32(hr))
	}

	devices := make([]*comObj, 0, count)
	for i := uint32(0); i < count; i++ {
		var dev *comObj
		hr, _, _ = syscall.SyscallN(coll.vtbl[4], uintptr(unsafe.Pointer(coll)), uintptr(i), uintptr(unsafe.Pointer(&dev)))
		if int32(hr) >= 0 && dev != nil {
			devices = append(devices, dev)
		}
	}
	defer func() {
		for _, d := range devices {
			comRelease(d)
		}
	}()
	return fn(devices)
}

func deviceGetMute(dev *comObj) (bool, error) {
	var epVol *comObj
	hr, _, _ := syscall.SyscallN(
		dev.vtbl[3],
		uintptr(unsafe.Pointer(dev)),
		uintptr(unsafe.Pointer(&iidIAudioEndpointVolume)),
		clsctxAll,
		0,
		uintptr(unsafe.Pointer(&epVol)),
	)
	if int32(hr) < 0 || epVol == nil {
		return false, fmt.Errorf("Activate(IAudioEndpointVolume) failed: 0x%08x", uint32(hr))
	}
	defer comRelease(epVol)
	var muted int32
	hr, _, _ = syscall.SyscallN(epVol.vtbl[15], uintptr(unsafe.Pointer(epVol)), uintptr(unsafe.Pointer(&muted)))
	if int32(hr) < 0 {
		return false, fmt.Errorf("GetMute failed: 0x%08x", uint32(hr))
	}
	return muted != 0, nil
}

func deviceSetMute(dev *comObj, muted bool) error {
	var epVol *comObj
	hr, _, _ := syscall.SyscallN(
		dev.vtbl[3],
		uintptr(unsafe.Pointer(dev)),
		uintptr(unsafe.Pointer(&iidIAudioEndpointVolume)),
		clsctxAll,
		0,
		uintptr(unsafe.Pointer(&epVol)),
	)
	if int32(hr) < 0 || epVol == nil {
		return fmt.Errorf("Activate(IAudioEndpointVolume) failed: 0x%08x", uint32(hr))
	}
	defer comRelease(epVol)
	var val uintptr
	if muted {
		val = 1
	}
	hr, _, _ = syscall.SyscallN(epVol.vtbl[14], uintptr(unsafe.Pointer(epVol)), val, 0)
	if int32(hr) < 0 {
		return fmt.Errorf("SetMute failed: 0x%08x", uint32(hr))
	}
	return nil
}

func (w *WindowsAudioController) InspectMics() (MicSnapshot, error) {
	w.mu.Lock()
	defer w.mu.Unlock()
	var snap MicSnapshot
	err := withAllCaptureDevices(func(devices []*comObj) error {
		snap.TotalMicCount = len(devices)
		if len(devices) == 0 {
			return fmt.Errorf("nenhum microfone ativo encontrado no Windows")
		}
		var callDevs []*comObj
		var otherDevs []*comObj
		callApp := ""
		otherApp := ""
		for _, dev := range devices {
			app, isCall, hasAny := inspectDeviceCaptureApp(dev)
			if !hasAny {
				continue
			}
			if isCall {
				callDevs = append(callDevs, dev)
				if callApp == "" {
					callApp = app
				}
			} else {
				otherDevs = append(otherDevs, dev)
				if otherApp == "" {
					otherApp = app
				}
			}
		}

		activeDevs := callDevs
		activeApp := callApp
		if len(activeDevs) == 0 {
			activeDevs = otherDevs
			activeApp = otherApp
		}

		if len(activeDevs) > 0 {
			snap.InUse = true
			snap.ActiveApp = activeApp
			snap.ActiveMicCount = len(activeDevs)
			activeMuted := 0
			for _, dev := range activeDevs {
				if m, err := deviceGetMute(dev); err == nil && m {
					activeMuted++
				}
			}
			// Report MUTED only when ALL actively-recording mics are muted (safe default!)
			snap.Muted = activeMuted == len(activeDevs)
			return nil
		}

		// No app actively recording -> read default comms/console mic state
		var defMuted int32
		errDef := withEndpointVolume(eCapture, eCommunications, func(vol *comObj) error {
			hr, _, _ := syscall.SyscallN(vol.vtbl[15], uintptr(unsafe.Pointer(vol)), uintptr(unsafe.Pointer(&defMuted)))
			if int32(hr) < 0 {
				return fmt.Errorf("GetMute failed: 0x%08x", uint32(hr))
			}
			return nil
		})
		if errDef == nil {
			snap.Muted = defMuted != 0
			return nil
		}
		m, errFirst := deviceGetMute(devices[0])
		snap.Muted = m
		return errFirst
	})
	return snap, err
}

func (w *WindowsAudioController) GetMicMuted() (bool, error) {
	snap, err := w.InspectMics()
	return snap.Muted, err
}

func (w *WindowsAudioController) SetMicMuted(muted bool) error {
	w.mu.Lock()
	defer w.mu.Unlock()
	return withAllCaptureDevices(func(devices []*comObj) error {
		if len(devices) == 0 {
			return fmt.Errorf("nenhum microfone ativo encontrado no Windows")
		}
		var callDevs []*comObj
		var otherDevs []*comObj
		for _, dev := range devices {
			_, isCall, hasAny := inspectDeviceCaptureApp(dev)
			if !hasAny {
				continue
			}
			if isCall {
				callDevs = append(callDevs, dev)
			} else {
				otherDevs = append(otherDevs, dev)
			}
		}
		// Priority: 1) exact mic(s) used by active call app (Teams/Discord/Zoom/Meet),
		//           2) any other actively recording app mic,
		//           3) all plugged-in capture mics when idle (so pre-mute works for any mic!).
		targets := callDevs
		if len(targets) == 0 {
			targets = otherDevs
		}
		if len(targets) == 0 {
			targets = devices
		}
		var lastErr error
		success := 0
		for _, dev := range targets {
			if err := deviceSetMute(dev, muted); err != nil {
				lastErr = err
			} else {
				success++
			}
		}
		if success == 0 && lastErr != nil {
			return lastErr
		}
		return nil
	})
}

func (w *WindowsAudioController) ToggleMicMuted() (bool, error) {
	snap, err := w.InspectMics()
	if err != nil {
		return false, err
	}
	target := !snap.Muted
	if err := w.SetMicMuted(target); err != nil {
		return snap.Muted, err
	}
	return target, nil
}

func (w *WindowsAudioController) GetMasterVolume() (int, error) {
	w.mu.Lock()
	defer w.mu.Unlock()
	var scalar float32
	err := withEndpointVolume(eRender, eConsole, func(vol *comObj) error {
		// IAudioEndpointVolume::GetMasterVolumeLevelScalar is vtable index 9
		hr, _, _ := syscall.SyscallN(vol.vtbl[9], uintptr(unsafe.Pointer(vol)), uintptr(unsafe.Pointer(&scalar)))
		if int32(hr) < 0 {
			return fmt.Errorf("GetMasterVolumeLevelScalar failed: 0x%08x", uint32(hr))
		}
		return nil
	})
	pct := int(math.Round(float64(scalar) * 100.0))
	if pct < 0 {
		pct = 0
	} else if pct > 100 {
		pct = 100
	}
	return pct, err
}

func (w *WindowsAudioController) SetMasterVolume(percent int) error {
	w.mu.Lock()
	defer w.mu.Unlock()
	if percent < 0 {
		percent = 0
	} else if percent > 100 {
		percent = 100
	}
	targetScalar := float32(percent) / 100.0
	return withEndpointVolume(eRender, eConsole, func(vol *comObj) error {
		return setVolumeBySteps(vol, targetScalar)
	})
}

func (w *WindowsAudioController) SendMediaKey(action string) error {
	var vk uintptr
	switch action {
	case "play", "pause", "play_pause":
		vk = vkMediaPlayPause
	case "next":
		vk = vkMediaNextTrack
	case "prev":
		vk = vkMediaPrevTrack
	case "stop":
		vk = vkMediaStop
	default:
		return fmt.Errorf("unknown media key: %s", action)
	}
	_, _, _ = procKeybdEvent.Call(vk, 0, 0, 0)
	_, _, _ = procKeybdEvent.Call(vk, 0, keyeventfKeyUp, 0)
	return nil
}

// setVolumeBySteps uses integer-only COM calls VolumeStepUp (16) / VolumeStepDown (17)
// to stay 100% immune to Windows x64 XMM float register calling convention in syscall.SyscallN.
func setVolumeBySteps(vol *comObj, targetScalar float32) error {
	var cur float32
	hr, _, _ := syscall.SyscallN(vol.vtbl[9], uintptr(unsafe.Pointer(vol)), uintptr(unsafe.Pointer(&cur)))
	if int32(hr) < 0 {
		return fmt.Errorf("GetMasterVolumeLevelScalar failed: 0x%08x", uint32(hr))
	}
	if targetScalar > 0.005 {
		_, _, _ = syscall.SyscallN(vol.vtbl[14], uintptr(unsafe.Pointer(vol)), 0, 0)
	}
	for i := 0; i < 55; i++ {
		diff := targetScalar - cur
		if math.Abs(float64(diff)) <= 0.015 {
			break
		}
		prev := cur
		if diff > 0 {
			_, _, _ = syscall.SyscallN(vol.vtbl[16], uintptr(unsafe.Pointer(vol)), 0)
		} else {
			_, _, _ = syscall.SyscallN(vol.vtbl[17], uintptr(unsafe.Pointer(vol)), 0)
		}
		hr, _, _ = syscall.SyscallN(vol.vtbl[9], uintptr(unsafe.Pointer(vol)), uintptr(unsafe.Pointer(&cur)))
		if int32(hr) < 0 || cur == prev {
			break
		}
	}
	return nil
}

// ============================================================================
// Windows Autostart Registry (HKCU\Software\Microsoft\Windows\CurrentVersion\Run)
// ============================================================================

const (
	hkeyCurrentUser = uintptr(0x80000001)
	keyQueryValue   = 0x0001
	keySetValue     = 0x0002
	regSz           = 1
	runKeyPath      = `Software\Microsoft\Windows\CurrentVersion\Run`
	runValueName    = "Band9PcBridge"
)

func IsAutostartEnabled() bool {
	sub, _ := syscall.UTF16PtrFromString(runKeyPath)
	val, _ := syscall.UTF16PtrFromString(runValueName)
	var hKey uintptr
	r, _, _ := procRegOpenKeyExW.Call(hkeyCurrentUser, uintptr(unsafe.Pointer(sub)), 0, keyQueryValue, uintptr(unsafe.Pointer(&hKey)))
	if r != 0 {
		return false
	}
	defer procRegCloseKey.Call(hKey)
	var typ uint32
	var sz uint32
	r, _, _ = procRegQueryValueExW.Call(hKey, uintptr(unsafe.Pointer(val)), 0, uintptr(unsafe.Pointer(&typ)), 0, uintptr(unsafe.Pointer(&sz)))
	return r == 0 && sz > 2
}

func SetAutostartEnabled(enable bool, exePath string) error {
	sub, _ := syscall.UTF16PtrFromString(runKeyPath)
	val, _ := syscall.UTF16PtrFromString(runValueName)
	var hKey uintptr
	r, _, _ := procRegOpenKeyExW.Call(hkeyCurrentUser, uintptr(unsafe.Pointer(sub)), 0, keySetValue, uintptr(unsafe.Pointer(&hKey)))
	if r != 0 {
		return fmt.Errorf("RegOpenKeyExW failed: %d", r)
	}
	defer procRegCloseKey.Call(hKey)
	if !enable {
		_, _, _ = procRegDeleteValueW.Call(hKey, uintptr(unsafe.Pointer(val)))
		return nil
	}
	cmd := fmt.Sprintf("\"%s\"", exePath)
	u16, _ := syscall.UTF16FromString(cmd)
	r, _, _ = procRegSetValueExW.Call(
		hKey,
		uintptr(unsafe.Pointer(val)),
		0,
		regSz,
		uintptr(unsafe.Pointer(&u16[0])),
		uintptr(len(u16)*2),
	)
	if r != 0 {
		return fmt.Errorf("RegSetValueExW failed: %d", r)
	}
	return nil
}
