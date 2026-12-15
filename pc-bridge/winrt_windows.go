//go:build windows

package main

import (
	"fmt"
	"runtime"
	"sort"
	"strings"
	"sync"
	"sync/atomic"
	"syscall"
	"time"
	"unsafe"
)

// Pure-Go zero-CGO WinRT integration for Microsoft Store MSIX:
// - Windows.UI.Notifications.Management.UserNotificationListener (official RAM event stream + dismissal sync)
// - Windows.ApplicationModel.StartupTask (official MSIX Launch-at-Login)
// - GetCurrentPackageFullName (MSIX Package Identity detection)
// Every IID and vtable index is verified directly against Windows SDK 10.0.26100.0 winrt headers.

var (
	modCombase = syscall.NewLazyDLL("combase.dll")

	procRoInitialize              = modCombase.NewProc("RoInitialize")
	procRoUninitialize            = modCombase.NewProc("RoUninitialize")
	procRoGetActivationFactory    = modCombase.NewProc("RoGetActivationFactory")
	procWindowsCreateString       = modCombase.NewProc("WindowsCreateString")
	procWindowsDeleteString       = modCombase.NewProc("WindowsDeleteString")
	procWindowsGetStringRawBuffer = modCombase.NewProc("WindowsGetStringRawBuffer")

	procGetCurrentPackageFullName = modKernel32.NewProc("GetCurrentPackageFullName")
	procRtlMoveMemory             = modKernel32.NewProc("RtlMoveMemory")
	procPeekMessageW              = modUser32.NewProc("PeekMessageW")
)

const (
	roInitSingleThreaded = 0
	roInitMultiThreaded  = 1

	sOK          = uintptr(0x00000000)
	eNoInterface = uintptr(0x80004002)

	asyncStatusStarted   = 0
	asyncStatusCompleted = 1

	notifAccessUnspecified = 0
	notifAccessAllowed     = 1
	notifAccessDenied      = 2

	notifKindToast = 1

	notifChangeAdded   = 0
	notifChangeRemoved = 1

	startupStateDisabled        = 0
	startupStateDisabledByUser  = 1
	startupStateEnabled         = 2
	startupStateDisabledByPol   = 3
	startupStateEnabledByPolicy = 4

	startupTaskID = "Band9PcBridgeStartup"
	pmRemove      = 0x0001
)

var (
	// Standard COM / WinRT base interfaces
	iidIUnknown     = winGUID{0x00000000, 0x0000, 0x0000, [8]byte{0xC0, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x46}}
	iidIAgileObject = winGUID{0x94EA2B94, 0xE9CC, 0x49E0, [8]byte{0xC0, 0xFF, 0xEE, 0x64, 0xCA, 0x8F, 0x5B, 0x90}}
	iidIAsyncInfo   = winGUID{0x00000036, 0x0000, 0x0000, [8]byte{0xC0, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x46}}

	// Windows.UI.Notifications.Management.IUserNotificationListenerStatics = {ff6123cf-4386-4aa3-b73d-b804e5b63b23}
	iidIUserNotificationListenerStatics = winGUID{0xFF6123CF, 0x4386, 0x4AA3, [8]byte{0xB7, 0x3D, 0xB8, 0x04, 0xE5, 0xB6, 0x3B, 0x23}}
	// ITypedEventHandler<UserNotificationListener, UserNotificationChangedEventArgs> = {10242902-b897-5507-9922-2c0a7d34464d}
	iidITypedEventHandlerUNL = winGUID{0x10242902, 0xB897, 0x5507, [8]byte{0x99, 0x22, 0x2C, 0x0A, 0x7D, 0x34, 0x46, 0x4D}}

	// Windows.ApplicationModel.IStartupTaskStatics = {ee5b60bd-a148-41a7-b26e-e8b88a1e62f8}
	iidIStartupTaskStatics = winGUID{0xEE5B60BD, 0xA148, 0x41A7, [8]byte{0xB2, 0x6E, 0xE8, 0xB8, 0x8A, 0x1E, 0x62, 0xF8}}
)

// IsPackagedMSIX reports whether the current process has Windows MSIX Package Identity.
func IsPackagedMSIX() bool {
	if err := procGetCurrentPackageFullName.Find(); err != nil {
		return false
	}
	var length uint32
	r, _, _ := procGetCurrentPackageFullName.Call(uintptr(unsafe.Pointer(&length)), 0)
	// ERROR_INSUFFICIENT_BUFFER (122) means we ARE packaged and need `length` UTF-16 chars
	return r == 122 || (r == 0 && length > 0)
}

func makeHString(s string) (uintptr, error) {
	u16, err := syscall.UTF16FromString(s)
	if err != nil {
		return 0, err
	}
	// UTF16FromString appends a trailing NUL; HSTRING length excludes NUL
	n := uint32(len(u16) - 1)
	var hstr uintptr
	hr, _, _ := procWindowsCreateString.Call(uintptr(unsafe.Pointer(&u16[0])), uintptr(n), uintptr(unsafe.Pointer(&hstr)))
	if int32(hr) < 0 {
		return 0, fmt.Errorf("WindowsCreateString failed: 0x%08x", uint32(hr))
	}
	return hstr, nil
}

func deleteHString(hstr uintptr) {
	if hstr != 0 {
		_, _, _ = procWindowsDeleteString.Call(hstr)
	}
}

func hstringToGo(hstr uintptr) string {
	if hstr == 0 {
		return ""
	}
	var n uint32
	ptr, _, _ := procWindowsGetStringRawBuffer.Call(hstr, uintptr(unsafe.Pointer(&n)))
	if ptr == 0 || n == 0 || n > 65536 {
		return ""
	}
	buf := make([]uint16, n)
	_, _, _ = procRtlMoveMemory.Call(uintptr(unsafe.Pointer(&buf[0])), ptr, uintptr(n)*2)
	return syscall.UTF16ToString(buf)
}

func roActivateFactory(className string, iid *winGUID) (*comObj, error) {
	hClass, err := makeHString(className)
	if err != nil {
		return nil, err
	}
	defer deleteHString(hClass)

	var factory *comObj
	hr, _, _ := procRoGetActivationFactory.Call(
		hClass,
		uintptr(unsafe.Pointer(iid)),
		uintptr(unsafe.Pointer(&factory)),
	)
	if int32(hr) < 0 || factory == nil {
		return nil, fmt.Errorf("RoGetActivationFactory(%s) failed: 0x%08x", className, uint32(hr))
	}
	return factory, nil
}

func winrtAwaitAsync(op *comObj, timeout time.Duration, pumpSTA bool) error {
	if op == nil {
		return fmt.Errorf("nil async operation")
	}
	var asyncInfo *comObj
	hr, _, _ := syscall.SyscallN(
		op.vtbl[0], // IUnknown::QueryInterface
		uintptr(unsafe.Pointer(op)),
		uintptr(unsafe.Pointer(&iidIAsyncInfo)),
		uintptr(unsafe.Pointer(&asyncInfo)),
	)
	if int32(hr) < 0 || asyncInfo == nil {
		return fmt.Errorf("QueryInterface(IAsyncInfo) failed: 0x%08x", uint32(hr))
	}
	defer comRelease(asyncInfo)

	deadline := time.Now().Add(timeout)
	for time.Now().Before(deadline) {
		var status uint32
		// IAsyncInfo::get_Status is vtable index 7
		hr, _, _ = syscall.SyscallN(asyncInfo.vtbl[7], uintptr(unsafe.Pointer(asyncInfo)), uintptr(unsafe.Pointer(&status)))
		if int32(hr) < 0 {
			return fmt.Errorf("IAsyncInfo::get_Status failed: 0x%08x", uint32(hr))
		}
		switch status {
		case asyncStatusCompleted:
			return nil
		case asyncStatusStarted:
			if pumpSTA {
				var m winMsg
				for {
					has, _, _ := procPeekMessageW.Call(uintptr(unsafe.Pointer(&m)), 0, 0, 0, pmRemove)
					if has == 0 {
						break
					}
					_, _, _ = procTranslateMessage.Call(uintptr(unsafe.Pointer(&m)))
					_, _, _ = procDispatchMessageW.Call(uintptr(unsafe.Pointer(&m)))
				}
			}
			time.Sleep(15 * time.Millisecond)
		default:
			var errCode uint32
			// IAsyncInfo::get_ErrorCode is vtable index 8
			_, _, _ = syscall.SyscallN(asyncInfo.vtbl[8], uintptr(unsafe.Pointer(asyncInfo)), uintptr(unsafe.Pointer(&errCode)))
			return fmt.Errorf("WinRT async status=%d hr=0x%08x", status, errCode)
		}
	}
	return fmt.Errorf("WinRT async timeout after %v", timeout)
}

func withWinRTMTA(fn func() error) error {
	runtime.LockOSThread()
	defer runtime.UnlockOSThread()

	hrInit, _, _ := procRoInitialize.Call(roInitMultiThreaded)
	if hrInit == 0 || hrInit == 1 {
		defer procRoUninitialize.Call()
	}
	return fn()
}

// ============================================================================
// Official MSIX Launch-at-Login: Windows.ApplicationModel.StartupTask
// ============================================================================

func withStartupTask(fn func(task *comObj) error) error {
	if !IsPackagedMSIX() {
		return fmt.Errorf("StartupTask requer instalação MSIX")
	}
	return withWinRTMTA(func() error {
		statics, err := roActivateFactory("Windows.ApplicationModel.StartupTask", &iidIStartupTaskStatics)
		if err != nil {
			return err
		}
		defer comRelease(statics)

		hTaskID, err := makeHString(startupTaskID)
		if err != nil {
			return err
		}
		defer deleteHString(hTaskID)

		// IStartupTaskStatics::GetAsync is vtable index 7
		var op *comObj
		hr, _, _ := syscall.SyscallN(statics.vtbl[7], uintptr(unsafe.Pointer(statics)), hTaskID, uintptr(unsafe.Pointer(&op)))
		if int32(hr) < 0 || op == nil {
			return fmt.Errorf("StartupTask::GetAsync failed: 0x%08x", uint32(hr))
		}
		defer comRelease(op)

		if err := winrtAwaitAsync(op, 5*time.Second, false); err != nil {
			return err
		}
		// IAsyncOperation<StartupTask>::GetResults is vtable index 8
		var task *comObj
		hr, _, _ = syscall.SyscallN(op.vtbl[8], uintptr(unsafe.Pointer(op)), uintptr(unsafe.Pointer(&task)))
		if int32(hr) < 0 || task == nil {
			return fmt.Errorf("StartupTask GetResults failed: 0x%08x", uint32(hr))
		}
		defer comRelease(task)
		return fn(task)
	})
}

func IsAutostartEnabled() bool {
	enabled := false
	_ = withStartupTask(func(task *comObj) error {
		var state uint32
		// IStartupTask::get_State is vtable index 8
		hr, _, _ := syscall.SyscallN(task.vtbl[8], uintptr(unsafe.Pointer(task)), uintptr(unsafe.Pointer(&state)))
		if int32(hr) >= 0 {
			enabled = state == startupStateEnabled || state == startupStateEnabledByPolicy
		}
		return nil
	})
	return enabled
}

func SetAutostartEnabled(enable bool, _ string) error {
	return withStartupTask(func(task *comObj) error {
		if !enable {
			// IStartupTask::Disable is vtable index 7
			hr, _, _ := syscall.SyscallN(task.vtbl[7], uintptr(unsafe.Pointer(task)))
			if int32(hr) < 0 {
				return fmt.Errorf("StartupTask::Disable failed: 0x%08x", uint32(hr))
			}
			return nil
		}
		// IStartupTask::RequestEnableAsync is vtable index 6
		var op *comObj
		hr, _, _ := syscall.SyscallN(task.vtbl[6], uintptr(unsafe.Pointer(task)), uintptr(unsafe.Pointer(&op)))
		if int32(hr) < 0 || op == nil {
			return fmt.Errorf("StartupTask::RequestEnableAsync failed: 0x%08x", uint32(hr))
		}
		defer comRelease(op)
		if err := winrtAwaitAsync(op, 5*time.Second, false); err != nil {
			return err
		}
		var newState uint32
		hr, _, _ = syscall.SyscallN(op.vtbl[8], uintptr(unsafe.Pointer(op)), uintptr(unsafe.Pointer(&newState)))
		if int32(hr) < 0 {
			return fmt.Errorf("StartupTask::RequestEnableAsync GetResults failed: 0x%08x", uint32(hr))
		}
		if newState != startupStateEnabled && newState != startupStateEnabledByPolicy {
			return fmt.Errorf("StartupTask não habilitado (state=%d — verifique Aplicativos de Inicialização do Windows)", newState)
		}
		return nil
	})
}

// ============================================================================
// Official WinRT UserNotificationListener (zero SQLite, 100% RAM event-driven)
// ============================================================================

type winrtChangedSignal struct {
	kind    uint32
	notifID uint32
}

type winrtHandlerVtbl struct {
	QueryInterface uintptr
	AddRef         uintptr
	Release        uintptr
	Invoke         uintptr
}

type winrtHandlerObj struct {
	vtbl     *winrtHandlerVtbl
	refCount int32
}

var (
	winrtHandlerOnce sync.Once
	winrtHandlerInst winrtHandlerObj
	winrtHandlerVtb  winrtHandlerVtbl

	winrtSignalMu sync.RWMutex
	winrtSignalCh chan winrtChangedSignal
)

func initWinRTHandler() {
	winrtHandlerOnce.Do(func() {
		winrtHandlerVtb = winrtHandlerVtbl{
			QueryInterface: syscall.NewCallback(winrtHandlerQI),
			AddRef:         syscall.NewCallback(winrtHandlerAddRef),
			Release:        syscall.NewCallback(winrtHandlerRelease),
			Invoke:         syscall.NewCallback(winrtHandlerInvoke),
		}
		winrtHandlerInst = winrtHandlerObj{
			vtbl:     &winrtHandlerVtb,
			refCount: 1,
		}
	})
}

func winrtHandlerQI(this, riid, ppv uintptr) uintptr {
	if riid == 0 || ppv == 0 {
		return eNoInterface
	}
	var want winGUID
	_, _, _ = procRtlMoveMemory.Call(uintptr(unsafe.Pointer(&want)), riid, unsafe.Sizeof(want))
	if want == iidIUnknown || want == iidIAgileObject || want == iidITypedEventHandlerUNL {
		atomic.AddInt32(&winrtHandlerInst.refCount, 1)
		out := this
		_, _, _ = procRtlMoveMemory.Call(ppv, uintptr(unsafe.Pointer(&out)), unsafe.Sizeof(out))
		return sOK
	}
	var zero uintptr
	_, _, _ = procRtlMoveMemory.Call(ppv, uintptr(unsafe.Pointer(&zero)), unsafe.Sizeof(zero))
	return eNoInterface
}

func winrtHandlerAddRef(_ uintptr) uintptr {
	return uintptr(atomic.AddInt32(&winrtHandlerInst.refCount, 1))
}

func winrtHandlerRelease(_ uintptr) uintptr {
	v := atomic.AddInt32(&winrtHandlerInst.refCount, -1)
	if v < 1 {
		atomic.StoreInt32(&winrtHandlerInst.refCount, 1)
		return 1
	}
	return uintptr(v)
}

func winrtHandlerInvoke(_, _, args uintptr) uintptr {
	if args == 0 {
		return sOK
	}
	// Read IUserNotificationChangedEventArgs vtable safely without unsafe.Pointer(uintptr)
	var vtblPtr uintptr
	_, _, _ = procRtlMoveMemory.Call(uintptr(unsafe.Pointer(&vtblPtr)), args, unsafe.Sizeof(vtblPtr))
	if vtblPtr == 0 {
		return sOK
	}
	var vtbl [10]uintptr
	_, _, _ = procRtlMoveMemory.Call(uintptr(unsafe.Pointer(&vtbl[0])), vtblPtr, unsafe.Sizeof(vtbl))

	var kind uint32
	var notifID uint32
	// vtable[6] = get_ChangeKind, vtable[7] = get_UserNotificationId
	_, _, _ = syscall.SyscallN(vtbl[6], args, uintptr(unsafe.Pointer(&kind)))
	_, _, _ = syscall.SyscallN(vtbl[7], args, uintptr(unsafe.Pointer(&notifID)))

	winrtSignalMu.RLock()
	ch := winrtSignalCh
	if ch != nil {
		select {
		case ch <- winrtChangedSignal{kind: kind, notifID: notifID}:
		default:
		}
	}
	winrtSignalMu.RUnlock()
	return sOK
}

func getCurrentListener() (*comObj, error) {
	statics, err := roActivateFactory("Windows.UI.Notifications.Management.UserNotificationListener", &iidIUserNotificationListenerStatics)
	if err != nil {
		return nil, err
	}
	defer comRelease(statics)

	// IUserNotificationListenerStatics::get_Current is vtable index 6
	var listener *comObj
	hr, _, _ := syscall.SyscallN(statics.vtbl[6], uintptr(unsafe.Pointer(statics)), uintptr(unsafe.Pointer(&listener)))
	if int32(hr) < 0 || listener == nil {
		return nil, fmt.Errorf("UserNotificationListener::get_Current failed: 0x%08x", uint32(hr))
	}
	return listener, nil
}

func accessStatusToString(code uint32) string {
	switch code {
	case notifAccessAllowed:
		return "allowed"
	case notifAccessDenied:
		return "denied"
	default:
		return "unspecified"
	}
}

func GetNotificationAccessStatus() string {
	if !IsPackagedMSIX() {
		return "unpackaged"
	}
	statusStr := "unspecified"
	_ = withWinRTMTA(func() error {
		listener, err := getCurrentListener()
		if err != nil {
			return err
		}
		defer comRelease(listener)
		var st uint32
		// IUserNotificationListener::GetAccessStatus is vtable index 7
		hr, _, _ := syscall.SyscallN(listener.vtbl[7], uintptr(unsafe.Pointer(listener)), uintptr(unsafe.Pointer(&st)))
		if int32(hr) >= 0 {
			statusStr = accessStatusToString(st)
		}
		return nil
	})
	return statusStr
}

// RequestNotificationAccess runs UserNotificationListener::RequestAccessAsync on an STA thread
// with a Win32 message pump so Windows can show the official consent prompt cleanly.
func RequestNotificationAccess() (string, error) {
	if !IsPackagedMSIX() {
		return "unpackaged", fmt.Errorf("pacote MSIX necessário para UserNotificationListener")
	}
	resCh := make(chan struct {
		status string
		err    error
	}, 1)

	go func() {
		runtime.LockOSThread()
		defer runtime.UnlockOSThread()

		hrInit, _, _ := procRoInitialize.Call(roInitSingleThreaded)
		if hrInit == 0 || hrInit == 1 {
			defer procRoUninitialize.Call()
		}

		listener, err := getCurrentListener()
		if err != nil {
			resCh <- struct {
				status string
				err    error
			}{"unspecified", err}
			return
		}
		defer comRelease(listener)

		var cur uint32
		if hr, _, _ := syscall.SyscallN(listener.vtbl[7], uintptr(unsafe.Pointer(listener)), uintptr(unsafe.Pointer(&cur))); int32(hr) >= 0 && cur == notifAccessAllowed {
			resCh <- struct {
				status string
				err    error
			}{"allowed", nil}
			return
		}

		// IUserNotificationListener::RequestAccessAsync is vtable index 6
		var op *comObj
		hr, _, _ := syscall.SyscallN(listener.vtbl[6], uintptr(unsafe.Pointer(listener)), uintptr(unsafe.Pointer(&op)))
		if int32(hr) < 0 || op == nil {
			resCh <- struct {
				status string
				err    error
			}{"unspecified", fmt.Errorf("RequestAccessAsync failed: 0x%08x", uint32(hr))}
			return
		}
		defer comRelease(op)

		if err := winrtAwaitAsync(op, 60*time.Second, true); err != nil {
			resCh <- struct {
				status string
				err    error
			}{"unspecified", err}
			return
		}
		var result uint32
		hr, _, _ = syscall.SyscallN(op.vtbl[8], uintptr(unsafe.Pointer(op)), uintptr(unsafe.Pointer(&result)))
		if int32(hr) < 0 {
			resCh <- struct {
				status string
				err    error
			}{"unspecified", fmt.Errorf("RequestAccessAsync GetResults failed: 0x%08x", uint32(hr))}
			return
		}
		resCh <- struct {
			status string
			err    error
		}{accessStatusToString(result), nil}
	}()

	res := <-resCh
	return res.status, res.err
}

type parsedUserNotification struct {
	ID          uint32
	AppID       string
	DisplayName string
	Title       string
	Body        string
	TimestampMs int64
}

func extractUserNotification(un *comObj) (parsedUserNotification, bool) {
	if un == nil {
		return parsedUserNotification{}, false
	}
	var out parsedUserNotification
	// IUserNotification::get_Id (vtable 8)
	_, _, _ = syscall.SyscallN(un.vtbl[8], uintptr(unsafe.Pointer(un)), uintptr(unsafe.Pointer(&out.ID)))

	// IUserNotification::get_CreationTime (vtable 9) -> FILETIME (int64 100ns ticks since 1601)
	var ft int64
	if hr, _, _ := syscall.SyscallN(un.vtbl[9], uintptr(unsafe.Pointer(un)), uintptr(unsafe.Pointer(&ft))); int32(hr) >= 0 {
		out.TimestampMs = windowsFiletimeToUnixMs(ft)
	}
	if out.TimestampMs <= 0 {
		out.TimestampMs = time.Now().UnixMilli()
	}

	// IUserNotification::get_AppInfo (vtable 7)
	var appInfo *comObj
	if hr, _, _ := syscall.SyscallN(un.vtbl[7], uintptr(unsafe.Pointer(un)), uintptr(unsafe.Pointer(&appInfo))); int32(hr) >= 0 && appInfo != nil {
		defer comRelease(appInfo)
		var hAumid uintptr
		// IAppInfo::get_AppUserModelId (vtable 7)
		if hr, _, _ := syscall.SyscallN(appInfo.vtbl[7], uintptr(unsafe.Pointer(appInfo)), uintptr(unsafe.Pointer(&hAumid))); int32(hr) >= 0 && hAumid != 0 {
			out.AppID = strings.TrimSpace(hstringToGo(hAumid))
			deleteHString(hAumid)
		}
		if out.AppID == "" {
			var hID uintptr
			// IAppInfo::get_Id (vtable 6)
			if hr, _, _ := syscall.SyscallN(appInfo.vtbl[6], uintptr(unsafe.Pointer(appInfo)), uintptr(unsafe.Pointer(&hID))); int32(hr) >= 0 && hID != 0 {
				out.AppID = strings.TrimSpace(hstringToGo(hID))
				deleteHString(hID)
			}
		}
		// IAppInfo::get_DisplayInfo (vtable 8) -> IAppDisplayInfo::get_DisplayName (vtable 6)
		var dispInfo *comObj
		if hr, _, _ := syscall.SyscallN(appInfo.vtbl[8], uintptr(unsafe.Pointer(appInfo)), uintptr(unsafe.Pointer(&dispInfo))); int32(hr) >= 0 && dispInfo != nil {
			var hName uintptr
			if hr, _, _ := syscall.SyscallN(dispInfo.vtbl[6], uintptr(unsafe.Pointer(dispInfo)), uintptr(unsafe.Pointer(&hName))); int32(hr) >= 0 && hName != 0 {
				out.DisplayName = strings.TrimSpace(hstringToGo(hName))
				deleteHString(hName)
			}
			comRelease(dispInfo)
		}
	}

	// IUserNotification::get_Notification (vtable 6) -> INotification::get_Visual (vtable 8)
	var notif *comObj
	if hr, _, _ := syscall.SyscallN(un.vtbl[6], uintptr(unsafe.Pointer(un)), uintptr(unsafe.Pointer(&notif))); int32(hr) >= 0 && notif != nil {
		defer comRelease(notif)
		var visual *comObj
		if hr, _, _ := syscall.SyscallN(notif.vtbl[8], uintptr(unsafe.Pointer(notif)), uintptr(unsafe.Pointer(&visual))); int32(hr) >= 0 && visual != nil {
			defer comRelease(visual)
			out.Title, out.Body = extractTextsFromVisual(visual)
		}
	}

	if out.DisplayName == "" {
		out.DisplayName = ResolveFriendlyAppName(out.AppID, "")
	}
	return out, true
}

func extractTextsFromVisual(visual *comObj) (string, string) {
	var binding *comObj
	if hTmpl, err := makeHString("ToastGeneric"); err == nil {
		// INotificationVisual::GetBinding (vtable 9)
		_, _, _ = syscall.SyscallN(visual.vtbl[9], uintptr(unsafe.Pointer(visual)), hTmpl, uintptr(unsafe.Pointer(&binding)))
		deleteHString(hTmpl)
	}
	if binding == nil {
		// Fallback: INotificationVisual::get_Bindings (vtable 8) -> IVector::GetAt(0) (vtable 6)
		var bindings *comObj
		if hr, _, _ := syscall.SyscallN(visual.vtbl[8], uintptr(unsafe.Pointer(visual)), uintptr(unsafe.Pointer(&bindings))); int32(hr) >= 0 && bindings != nil {
			var sz uint32
			if hr, _, _ := syscall.SyscallN(bindings.vtbl[7], uintptr(unsafe.Pointer(bindings)), uintptr(unsafe.Pointer(&sz))); int32(hr) >= 0 && sz > 0 {
				_, _, _ = syscall.SyscallN(bindings.vtbl[6], uintptr(unsafe.Pointer(bindings)), 0, uintptr(unsafe.Pointer(&binding)))
			}
			comRelease(bindings)
		}
	}
	if binding == nil {
		return "", ""
	}
	defer comRelease(binding)

	// INotificationBinding::GetTextElements (vtable 11) -> IVectorView<AdaptiveNotificationText>
	var textVec *comObj
	hr, _, _ := syscall.SyscallN(binding.vtbl[11], uintptr(unsafe.Pointer(binding)), uintptr(unsafe.Pointer(&textVec)))
	if int32(hr) < 0 || textVec == nil {
		return "", ""
	}
	defer comRelease(textVec)

	var count uint32
	if hr, _, _ := syscall.SyscallN(textVec.vtbl[7], uintptr(unsafe.Pointer(textVec)), uintptr(unsafe.Pointer(&count))); int32(hr) < 0 || count == 0 {
		return "", ""
	}
	if count > 16 {
		count = 16
	}

	lines := make([]string, 0, count)
	for i := uint32(0); i < count; i++ {
		var elem *comObj
		if hr, _, _ := syscall.SyscallN(textVec.vtbl[6], uintptr(unsafe.Pointer(textVec)), uintptr(i), uintptr(unsafe.Pointer(&elem))); int32(hr) < 0 || elem == nil {
			continue
		}
		var hTxt uintptr
		// IAdaptiveNotificationText::get_Text (vtable 6)
		if hr, _, _ := syscall.SyscallN(elem.vtbl[6], uintptr(unsafe.Pointer(elem)), uintptr(unsafe.Pointer(&hTxt))); int32(hr) >= 0 && hTxt != 0 {
			line := normalizeNotificationLine(hstringToGo(hTxt))
			deleteHString(hTxt)
			if line != "" {
				lines = append(lines, line)
			}
		}
		comRelease(elem)
	}

	switch len(lines) {
	case 0:
		return "", ""
	case 1:
		return "", lines[0]
	default:
		return lines[0], strings.Join(lines[1:], "\n")
	}
}

func snapshotActionCenterNotifications(listener *comObj) []parsedUserNotification {
	if listener == nil {
		return nil
	}
	// IUserNotificationListener::GetNotificationsAsync(NotificationKinds_Toast) is vtable index 10
	var op *comObj
	hr, _, _ := syscall.SyscallN(listener.vtbl[10], uintptr(unsafe.Pointer(listener)), uintptr(notifKindToast), uintptr(unsafe.Pointer(&op)))
	if int32(hr) < 0 || op == nil {
		return nil
	}
	defer comRelease(op)

	if err := winrtAwaitAsync(op, 5*time.Second, false); err != nil {
		return nil
	}
	var vec *comObj
	hr, _, _ = syscall.SyscallN(op.vtbl[8], uintptr(unsafe.Pointer(op)), uintptr(unsafe.Pointer(&vec)))
	if int32(hr) < 0 || vec == nil {
		return nil
	}
	defer comRelease(vec)

	var count uint32
	if hr, _, _ := syscall.SyscallN(vec.vtbl[7], uintptr(unsafe.Pointer(vec)), uintptr(unsafe.Pointer(&count))); int32(hr) < 0 || count == 0 {
		return nil
	}
	if count > 128 {
		count = 128
	}

	out := make([]parsedUserNotification, 0, count)
	for i := uint32(0); i < count; i++ {
		var item *comObj
		if hr, _, _ := syscall.SyscallN(vec.vtbl[6], uintptr(unsafe.Pointer(vec)), uintptr(i), uintptr(unsafe.Pointer(&item))); int32(hr) < 0 || item == nil {
			continue
		}
		if parsed, ok := extractUserNotification(item); ok {
			out = append(out, parsed)
		}
		comRelease(item)
	}
	return out
}

func ListWindowsNotifyApps(cfgStore *ConfigStore) ([]WindowsNotifyApp, error) {
	allowedSet := make(map[string]string)
	for _, a := range cfgStore.GetNotifyAllowedApps() {
		allowedSet[strings.ToLower(a)] = a
	}

	byID := make(map[string]WindowsNotifyApp)
	addOrMerge := func(id, displayName string, liveCount int, featured bool) {
		id = strings.TrimSpace(id)
		if id == "" {
			return
		}
		low := strings.ToLower(id)
		_, isAllowed := allowedSet[low]
		friendly := ResolveFriendlyAppName(id, displayName)
		if prev, ok := byID[low]; ok {
			if liveCount > prev.ToastCount {
				prev.ToastCount = liveCount
			}
			prev.Featured = prev.Featured || featured || isAllowed
			prev.Allowed = prev.Allowed || isAllowed
			if displayName != "" && (prev.DisplayName == prev.ID || prev.DisplayName == "") {
				prev.DisplayName = friendly
			}
			byID[low] = prev
		} else {
			byID[low] = WindowsNotifyApp{
				ID:          id,
				DisplayName: friendly,
				ToastCount:  liveCount,
				Featured:    featured || isAllowed,
				Allowed:     isAllowed,
			}
		}
	}

	// 1. Live Action Center apps via official WinRT UserNotificationListener
	if IsPackagedMSIX() {
		_ = withWinRTMTA(func() error {
			listener, err := getCurrentListener()
			if err != nil {
				return err
			}
			defer comRelease(listener)
			var st uint32
			if hr, _, _ := syscall.SyscallN(listener.vtbl[7], uintptr(unsafe.Pointer(listener)), uintptr(unsafe.Pointer(&st))); int32(hr) < 0 || st != notifAccessAllowed {
				return nil
			}
			counts := make(map[string]int)
			names := make(map[string]string)
			origID := make(map[string]string)
			for _, n := range snapshotActionCenterNotifications(listener) {
				if n.AppID == "" {
					continue
				}
				low := strings.ToLower(n.AppID)
				counts[low]++
				if n.DisplayName != "" {
					names[low] = n.DisplayName
				}
				origID[low] = n.AppID
				cfgStore.RecordSeenNotifyApp(n.AppID, n.DisplayName, false)
			}
			for low, cnt := range counts {
				addOrMerge(origID[low], names[low], cnt, true)
			}
			return nil
		})
	}

	// 2. Apps previously seen live via UserNotificationListener
	for _, seen := range cfgStore.GetSeenNotifyApps() {
		addOrMerge(seen.ID, seen.DisplayName, seen.ToastCount, true)
	}

	// 3. Well-known desktop presets (GitHub/Copilot, Teams, VS Code, Outlook, etc.)
	for _, preset := range WellKnownDesktopApps {
		addOrMerge(preset.ID, preset.DisplayName, 0, true)
	}

	// 4. Always preserve user's custom allowed apps
	for _, orig := range allowedSet {
		addOrMerge(orig, "", 0, true)
	}

	out := make([]WindowsNotifyApp, 0, len(byID))
	for _, a := range byID {
		out = append(out, a)
	}
	sort.Slice(out, func(i, j int) bool {
		if out[i].Allowed != out[j].Allowed {
			return out[i].Allowed
		}
		if out[i].ToastCount != out[j].ToastCount {
			return out[i].ToastCount > out[j].ToastCount
		}
		return strings.ToLower(out[i].DisplayName) < strings.ToLower(out[j].DisplayName)
	})
	return out, nil
}

type WindowsNotificationWatcher struct {
	cfgStore  *ConfigStore
	hub       *NotificationHub
	onStatus  func()
	mu        sync.Mutex
	running   bool
	stopCh    chan struct{}
	doneCh    chan struct{}
	recheckCh chan struct{}
}

func NewWindowsNotificationWatcher(cfgStore *ConfigStore, hub *NotificationHub, onStatus func()) *WindowsNotificationWatcher {
	return &WindowsNotificationWatcher{
		cfgStore: cfgStore,
		hub:      hub,
		onStatus: onStatus,
	}
}

func (w *WindowsNotificationWatcher) Start() {
	w.mu.Lock()
	if w.running {
		w.mu.Unlock()
		return
	}
	if !IsPackagedMSIX() {
		w.mu.Unlock()
		return
	}
	w.running = true
	w.stopCh = make(chan struct{})
	w.doneCh = make(chan struct{})
	w.recheckCh = make(chan struct{}, 2)
	stopCh := w.stopCh
	doneCh := w.doneCh
	recheckCh := w.recheckCh
	w.mu.Unlock()

	go w.runLoop(stopCh, doneCh, recheckCh)
}

// RevalidateAccess prompts Windows for notification permission (if needed) and attaches the
// WinRT NotificationChanged event immediately if granted.
func (w *WindowsNotificationWatcher) RevalidateAccess() (string, error) {
	status, err := RequestNotificationAccess()
	w.mu.Lock()
	ch := w.recheckCh
	w.mu.Unlock()
	if ch != nil {
		select {
		case ch <- struct{}{}:
		default:
		}
	}
	if w.onStatus != nil {
		w.onStatus()
	}
	return status, err
}

func (w *WindowsNotificationWatcher) Stop() {
	w.mu.Lock()
	if !w.running {
		w.mu.Unlock()
		return
	}
	w.running = false
	stopCh := w.stopCh
	doneCh := w.doneCh
	w.mu.Unlock()

	close(stopCh)
	select {
	case <-doneCh:
	case <-time.After(2 * time.Second):
	}
}

func (w *WindowsNotificationWatcher) runLoop(stopCh, doneCh, recheckCh chan struct{}) {
	defer close(doneCh)

	// Prompt for permission once on startup if status is still Unspecified
	if GetNotificationAccessStatus() == "unspecified" {
		_, _ = RequestNotificationAccess()
		if w.onStatus != nil {
			w.onStatus()
		}
	}

	runtime.LockOSThread()
	defer runtime.UnlockOSThread()

	hrInit, _, _ := procRoInitialize.Call(roInitMultiThreaded)
	if hrInit == 0 || hrInit == 1 {
		defer procRoUninitialize.Call()
	}

	initWinRTHandler()
	sigCh := make(chan winrtChangedSignal, 64)
	winrtSignalMu.Lock()
	winrtSignalCh = sigCh
	winrtSignalMu.Unlock()
	defer func() {
		winrtSignalMu.Lock()
		if winrtSignalCh == sigCh {
			winrtSignalCh = nil
		}
		winrtSignalMu.Unlock()
	}()

	var listener *comObj
	var token int64
	registered := false
	forwarded := make(map[uint32]string) // notifID -> appID for bi-directional dismiss

	detach := func() {
		if registered && listener != nil {
			// IUserNotificationListener::remove_NotificationChanged (vtable 9)
			_, _, _ = syscall.SyscallN(listener.vtbl[9], uintptr(unsafe.Pointer(listener)), uintptr(token))
			registered = false
			token = 0
		}
		if listener != nil {
			comRelease(listener)
			listener = nil
		}
	}
	defer detach()

	tryAttach := func() {
		if registered {
			return
		}
		l, err := getCurrentListener()
		if err != nil {
			return
		}
		var st uint32
		if hr, _, _ := syscall.SyscallN(l.vtbl[7], uintptr(unsafe.Pointer(l)), uintptr(unsafe.Pointer(&st))); int32(hr) < 0 || st != notifAccessAllowed {
			comRelease(l)
			return
		}
		// Seed currently-present apps into seen list so dashboard is populated immediately
		for _, n := range snapshotActionCenterNotifications(l) {
			if n.AppID != "" {
				w.cfgStore.RecordSeenNotifyApp(n.AppID, n.DisplayName, false)
			}
		}
		// Register real WinRT event handler (vtable 8 = add_NotificationChanged)
		var tok int64
		hr, _, _ := syscall.SyscallN(
			l.vtbl[8],
			uintptr(unsafe.Pointer(l)),
			uintptr(unsafe.Pointer(&winrtHandlerInst)),
			uintptr(unsafe.Pointer(&tok)),
		)
		if int32(hr) < 0 {
			comRelease(l)
			return
		}
		listener = l
		token = tok
		registered = true
		if w.onStatus != nil {
			w.onStatus()
		}
	}

	tryAttach()

	for {
		select {
		case <-stopCh:
			return
		case <-recheckCh:
			tryAttach()
		case sig := <-sigCh:
			if !registered || listener == nil {
				continue
			}
			switch sig.kind {
			case notifChangeAdded:
				var un *comObj
				// IUserNotificationListener::GetNotification (vtable 11)
				hr, _, _ := syscall.SyscallN(listener.vtbl[11], uintptr(unsafe.Pointer(listener)), uintptr(sig.notifID), uintptr(unsafe.Pointer(&un)))
				if int32(hr) < 0 || un == nil {
					continue
				}
				parsed, ok := extractUserNotification(un)
				comRelease(un)
				if !ok {
					continue
				}
				if parsed.AppID != "" {
					w.cfgStore.RecordSeenNotifyApp(parsed.AppID, parsed.DisplayName, true)
				}
				if w.hub == nil || w.hub.ClientCount() == 0 || !w.cfgStore.IsNotifyAppAllowed(parsed.AppID) {
					continue
				}
				if parsed.Title == "" && parsed.Body == "" {
					continue
				}
				title := parsed.Title
				if title == "" {
					title = parsed.DisplayName
				}
				forwarded[parsed.ID] = parsed.AppID
				if len(forwarded) > 256 {
					// Trim oldest arbitrary entry if unbounded
					for k := range forwarded {
						delete(forwarded, k)
						break
					}
				}
				w.hub.Publish(PcNotificationEvent{
					Action:      "add",
					ID:          int64(parsed.ID),
					AppID:       parsed.AppID,
					AppName:     parsed.DisplayName,
					Title:       title,
					Body:        parsed.Body,
					TimestampMs: parsed.TimestampMs,
				})

			case notifChangeRemoved:
				appID, wasSent := forwarded[sig.notifID]
				if !wasSent {
					continue
				}
				delete(forwarded, sig.notifID)
				if w.hub != nil && w.hub.ClientCount() > 0 {
					w.hub.Publish(PcNotificationEvent{
						Action:  "remove",
						ID:      int64(sig.notifID),
						AppID:   appID,
						AppName: ResolveFriendlyAppName(appID, ""),
					})
				}
			}
		}
	}
}
