//go:build windows

package main

import (
	"fmt"
	"math"
	"runtime"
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
)

const (
	clsctxAll        = 23
	coinitMulti      = 0x0 // COINIT_MULTITHREADED
	eRender          = 0   // Speakers / Headphones
	eCapture         = 1   // Microphone
	eConsole         = 0
	eCommunications  = 2
	vkMediaNextTrack = 0xB0
	vkMediaPrevTrack = 0xB1
	vkMediaStop      = 0xB2
	vkMediaPlayPause = 0xB3
	keyeventfKeyUp   = 0x0002
)

type comObj struct {
	vtbl *[32]uintptr
}

func comRelease(obj *comObj) {
	if obj != nil && obj.vtbl != nil {
		_, _, _ = syscall.SyscallN(obj.vtbl[2], uintptr(unsafe.Pointer(obj)))
	}
}

type AudioController interface {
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

func (w *WindowsAudioController) GetMicMuted() (bool, error) {
	w.mu.Lock()
	defer w.mu.Unlock()
	var muted int32
	err := withEndpointVolume(eCapture, eCommunications, func(vol *comObj) error {
		// IAudioEndpointVolume::GetMute is vtable index 15
		hr, _, _ := syscall.SyscallN(vol.vtbl[15], uintptr(unsafe.Pointer(vol)), uintptr(unsafe.Pointer(&muted)))
		if int32(hr) < 0 {
			return fmt.Errorf("GetMute failed: 0x%08x", uint32(hr))
		}
		return nil
	})
	return muted != 0, err
}

func (w *WindowsAudioController) SetMicMuted(muted bool) error {
	w.mu.Lock()
	defer w.mu.Unlock()
	var val uintptr
	if muted {
		val = 1
	}
	errComms := withEndpointVolume(eCapture, eCommunications, func(vol *comObj) error {
		// IAudioEndpointVolume::SetMute is vtable index 14
		hr, _, _ := syscall.SyscallN(vol.vtbl[14], uintptr(unsafe.Pointer(vol)), val, 0)
		if int32(hr) < 0 {
			return fmt.Errorf("SetMute failed: 0x%08x", uint32(hr))
		}
		return nil
	})
	_ = withEndpointVolume(eCapture, eConsole, func(vol *comObj) error {
		_, _, _ = syscall.SyscallN(vol.vtbl[14], uintptr(unsafe.Pointer(vol)), val, 0)
		return nil
	})
	return errComms
}

func (w *WindowsAudioController) ToggleMicMuted() (bool, error) {
	cur, err := w.GetMicMuted()
	if err != nil {
		return false, err
	}
	target := !cur
	if err := w.SetMicMuted(target); err != nil {
		return cur, err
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
