//go:build windows

package main

import (
	"fmt"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"sync"
	"syscall"
	"time"
	"unsafe"
)

// Pure-Go zero-CGO Windows 10/11 notification reader & event-driven watcher.
// Uses built-in C:\Windows\System32\winsqlite3.dll (read-only URI mode, closed immediately
// after each query so Windows WAL checkpoints are never blocked) + Win32
// FindFirstChangeNotificationW so idle CPU is 0.00%.

var (
	modWinSQLite3 = syscall.NewLazyDLL("winsqlite3.dll")

	procSQLiteOpenV2      = modWinSQLite3.NewProc("sqlite3_open_v2")
	procSQLiteBusyTimeout = modWinSQLite3.NewProc("sqlite3_busy_timeout")
	procSQLitePrepareV2   = modWinSQLite3.NewProc("sqlite3_prepare_v2")
	procSQLiteBindInt64   = modWinSQLite3.NewProc("sqlite3_bind_int64")
	procSQLiteStep        = modWinSQLite3.NewProc("sqlite3_step")
	procSQLiteColInt64    = modWinSQLite3.NewProc("sqlite3_column_int64")
	procSQLiteColText     = modWinSQLite3.NewProc("sqlite3_column_text")
	procSQLiteColBlob     = modWinSQLite3.NewProc("sqlite3_column_blob")
	procSQLiteColBytes    = modWinSQLite3.NewProc("sqlite3_column_bytes")
	procSQLiteFinalize    = modWinSQLite3.NewProc("sqlite3_finalize")
	procSQLiteCloseV2     = modWinSQLite3.NewProc("sqlite3_close_v2")

	procFindFirstChangeNotifW = modKernel32.NewProc("FindFirstChangeNotificationW")
	procFindNextChangeNotif   = modKernel32.NewProc("FindNextChangeNotification")
	procFindCloseChangeNotif  = modKernel32.NewProc("FindCloseChangeNotification")
	procCreateEventW          = modKernel32.NewProc("CreateEventW")
	procSetEvent              = modKernel32.NewProc("SetEvent")
	procWaitForMultipleObjs   = modKernel32.NewProc("WaitForMultipleObjects")
	procRtlMoveMemory         = modKernel32.NewProc("RtlMoveMemory")
)

const (
	sqliteOK           = 0
	sqliteRow          = 100
	sqliteOpenReadOnly = 0x00000001
	sqliteOpenURI      = 0x00000040

	fileNotifyChangeFileName  = 0x00000001
	fileNotifyChangeSize      = 0x00000008
	fileNotifyChangeLastWrite = 0x00000010
	waitInfinite              = 0xFFFFFFFF
	waitObject0               = 0x00000000
	invalidHandleValue        = ^uintptr(0)
)

func wpnNotificationsDir() string {
	base := os.Getenv("LOCALAPPDATA")
	if base == "" {
		return ""
	}
	return filepath.Join(base, "Microsoft", "Windows", "Notifications")
}

func wpnDatabasePath() string {
	dir := wpnNotificationsDir()
	if dir == "" {
		return ""
	}
	return filepath.Join(dir, "wpndatabase.db")
}

func cStringBytes(s string) []byte {
	b := make([]byte, len(s)+1)
	copy(b, s)
	return b
}

func sqliteColumnString(stmt uintptr, col int) string {
	n, _, _ := procSQLiteColBytes.Call(stmt, uintptr(col))
	sz := int(int32(n))
	if sz <= 0 || sz > 256*1024 {
		return ""
	}
	ptr, _, _ := procSQLiteColBlob.Call(stmt, uintptr(col))
	if ptr == 0 {
		ptr, _, _ = procSQLiteColText.Call(stmt, uintptr(col))
	}
	if ptr == 0 {
		return ""
	}
	cp := make([]byte, sz)
	_, _, _ = procRtlMoveMemory.Call(uintptr(unsafe.Pointer(&cp[0])), ptr, uintptr(sz))
	return string(cp)
}

func withWpnDB(fn func(db uintptr) error) error {
	if err := modWinSQLite3.Load(); err != nil {
		return fmt.Errorf("winsqlite3.dll indisponível: %w", err)
	}
	dbPath := wpnDatabasePath()
	if dbPath == "" {
		return fmt.Errorf("LOCALAPPDATA indisponível")
	}
	if _, err := os.Stat(dbPath); err != nil {
		return err
	}
	uri := "file:" + strings.ReplaceAll(dbPath, `\`, `/`) + "?mode=ro"
	uriBytes := cStringBytes(uri)

	var db uintptr
	rc, _, _ := procSQLiteOpenV2.Call(
		uintptr(unsafe.Pointer(&uriBytes[0])),
		uintptr(unsafe.Pointer(&db)),
		uintptr(sqliteOpenReadOnly|sqliteOpenURI),
		0,
	)
	if int32(rc) != sqliteOK || db == 0 {
		if db != 0 {
			_, _, _ = procSQLiteCloseV2.Call(db)
		}
		return fmt.Errorf("sqlite3_open_v2 rc=%d", int32(rc))
	}
	defer procSQLiteCloseV2.Call(db)
	_, _, _ = procSQLiteBusyTimeout.Call(db, 1500)
	return fn(db)
}

func queryMaxNotificationOrder() (int64, error) {
	var maxOrd int64
	err := withWpnDB(func(db uintptr) error {
		sqlBytes := cStringBytes("SELECT COALESCE(MAX([Order]), 0) FROM Notification")
		var stmt uintptr
		rc, _, _ := procSQLitePrepareV2.Call(db, uintptr(unsafe.Pointer(&sqlBytes[0])), ^uintptr(0), uintptr(unsafe.Pointer(&stmt)), 0)
		if int32(rc) != sqliteOK || stmt == 0 {
			return fmt.Errorf("prepare max order rc=%d", int32(rc))
		}
		defer procSQLiteFinalize.Call(stmt)
		stepRc, _, _ := procSQLiteStep.Call(stmt)
		if int32(stepRc) == sqliteRow {
			v, _, _ := procSQLiteColInt64.Call(stmt, 0)
			maxOrd = int64(v)
		}
		return nil
	})
	return maxOrd, err
}

type rawToastRow struct {
	Order       int64
	ID          int64
	PrimaryID   string
	DisplayName string
	ArrivalTime int64
	Payload     string
}

func queryNewToastsSince(afterOrder int64) ([]rawToastRow, int64, error) {
	var rows []rawToastRow
	var currentMax int64
	err := withWpnDB(func(db uintptr) error {
		// Check current max order first so DB compaction/reset is handled gracefully
		maxSQL := cStringBytes("SELECT COALESCE(MAX([Order]), 0) FROM Notification")
		var maxStmt uintptr
		if rc, _, _ := procSQLitePrepareV2.Call(db, uintptr(unsafe.Pointer(&maxSQL[0])), ^uintptr(0), uintptr(unsafe.Pointer(&maxStmt)), 0); int32(rc) == sqliteOK && maxStmt != 0 {
			if s, _, _ := procSQLiteStep.Call(maxStmt); int32(s) == sqliteRow {
				v, _, _ := procSQLiteColInt64.Call(maxStmt, 0)
				currentMax = int64(v)
			}
			_, _, _ = procSQLiteFinalize.Call(maxStmt)
		}
		if currentMax < afterOrder {
			return nil
		}

		q := cStringBytes(`
SELECT n.[Order], n.Id, COALESCE(h.PrimaryId, ''),
       COALESCE((SELECT a.AssetValue FROM HandlerAssets a WHERE a.HandlerId = h.RecordId AND a.AssetKey = 'DisplayName' LIMIT 1), ''),
       COALESCE(n.ArrivalTime, 0),
       COALESCE(n.Payload, '')
FROM Notification n
LEFT JOIN NotificationHandler h ON n.HandlerId = h.RecordId
WHERE n.Type = 'toast' AND n.[Order] > ?1
ORDER BY n.[Order] ASC
LIMIT 32`)
		var stmt uintptr
		rc, _, _ := procSQLitePrepareV2.Call(db, uintptr(unsafe.Pointer(&q[0])), ^uintptr(0), uintptr(unsafe.Pointer(&stmt)), 0)
		if int32(rc) != sqliteOK || stmt == 0 {
			return fmt.Errorf("prepare toast query rc=%d", int32(rc))
		}
		defer procSQLiteFinalize.Call(stmt)

		_, _, _ = procSQLiteBindInt64.Call(stmt, 1, uintptr(afterOrder))
		for {
			s, _, _ := procSQLiteStep.Call(stmt)
			if int32(s) != sqliteRow {
				break
			}
			ord, _, _ := procSQLiteColInt64.Call(stmt, 0)
			id, _, _ := procSQLiteColInt64.Call(stmt, 1)
			pid := sqliteColumnString(stmt, 2)
			disp := sqliteColumnString(stmt, 3)
			arr, _, _ := procSQLiteColInt64.Call(stmt, 4)
			pay := sqliteColumnString(stmt, 5)
			rows = append(rows, rawToastRow{
				Order:       int64(ord),
				ID:          int64(id),
				PrimaryID:   pid,
				DisplayName: disp,
				ArrivalTime: int64(arr),
				Payload:     pay,
			})
		}
		return nil
	})
	return rows, currentMax, err
}

func ListWindowsNotifyApps(cfgStore *ConfigStore) ([]WindowsNotifyApp, error) {
	allowedSet := make(map[string]string)
	for _, a := range cfgStore.GetNotifyAllowedApps() {
		allowedSet[strings.ToLower(a)] = a
	}

	byID := make(map[string]WindowsNotifyApp)
	err := withWpnDB(func(db uintptr) error {
		q := cStringBytes(`
SELECT h.PrimaryId,
       COALESCE((SELECT a.AssetValue FROM HandlerAssets a WHERE a.HandlerId = h.RecordId AND a.AssetKey = 'DisplayName' LIMIT 1), ''),
       COUNT(n.Id)
FROM NotificationHandler h
LEFT JOIN Notification n ON n.HandlerId = h.RecordId AND n.Type = 'toast'
GROUP BY h.RecordId`)
		var stmt uintptr
		rc, _, _ := procSQLitePrepareV2.Call(db, uintptr(unsafe.Pointer(&q[0])), ^uintptr(0), uintptr(unsafe.Pointer(&stmt)), 0)
		if int32(rc) != sqliteOK || stmt == 0 {
			return fmt.Errorf("prepare handlers query rc=%d", int32(rc))
		}
		defer procSQLiteFinalize.Call(stmt)

		for {
			s, _, _ := procSQLiteStep.Call(stmt)
			if int32(s) != sqliteRow {
				break
			}
			pid := strings.TrimSpace(sqliteColumnString(stmt, 0))
			if pid == "" {
				continue
			}
			disp := sqliteColumnString(stmt, 1)
			cntV, _, _ := procSQLiteColInt64.Call(stmt, 2)
			cnt := int(int64(cntV))

			low := strings.ToLower(pid)
			_, isAllowed := allowedSet[low]
			if IsNoisyInternalHandler(pid) && !isAllowed && cnt == 0 {
				continue
			}
			friendly := ResolveFriendlyAppName(pid, disp)
			featured := isAllowed || cnt > 0 || IsWellKnownUserApp(pid)

			if prev, exists := byID[low]; exists {
				prev.ToastCount += cnt
				prev.Featured = prev.Featured || featured
				prev.Allowed = prev.Allowed || isAllowed
				if prev.DisplayName == prev.ID && friendly != pid {
					prev.DisplayName = friendly
				}
				byID[low] = prev
			} else {
				byID[low] = WindowsNotifyApp{
					ID:          pid,
					DisplayName: friendly,
					ToastCount:  cnt,
					Featured:    featured,
					Allowed:     isAllowed,
				}
			}
		}
		return nil
	})

	// Ensure user's previously saved apps always remain visible even if DB was cleared
	for low, origID := range allowedSet {
		if _, ok := byID[low]; !ok {
			byID[low] = WindowsNotifyApp{
				ID:          origID,
				DisplayName: ResolveFriendlyAppName(origID, ""),
				Featured:    true,
				Allowed:     true,
			}
		}
	}

	out := make([]WindowsNotifyApp, 0, len(byID))
	for _, app := range byID {
		out = append(out, app)
	}
	sort.Slice(out, func(i, j int) bool {
		if out[i].Allowed != out[j].Allowed {
			return out[i].Allowed
		}
		if out[i].ToastCount != out[j].ToastCount {
			return out[i].ToastCount > out[j].ToastCount
		}
		if out[i].Featured != out[j].Featured {
			return out[i].Featured
		}
		return strings.ToLower(out[i].DisplayName) < strings.ToLower(out[j].DisplayName)
	})
	return out, err
}

type WindowsNotificationWatcher struct {
	cfgStore  *ConfigStore
	hub       *NotificationHub
	mu        sync.Mutex
	stopEvent uintptr
	running   bool
	doneCh    chan struct{}
	lastOrder int64
}

func NewWindowsNotificationWatcher(cfgStore *ConfigStore, hub *NotificationHub) *WindowsNotificationWatcher {
	return &WindowsNotificationWatcher{
		cfgStore: cfgStore,
		hub:      hub,
	}
}

func (w *WindowsNotificationWatcher) Start() {
	w.mu.Lock()
	if w.running {
		w.mu.Unlock()
		return
	}
	dir := wpnNotificationsDir()
	if dir == "" {
		w.mu.Unlock()
		return
	}
	ev, _, _ := procCreateEventW.Call(0, 1, 0, 0) // manual-reset event
	if ev == 0 {
		w.mu.Unlock()
		return
	}
	if maxOrd, err := queryMaxNotificationOrder(); err == nil {
		w.lastOrder = maxOrd
	}
	w.stopEvent = ev
	w.doneCh = make(chan struct{})
	w.running = true
	w.mu.Unlock()

	go w.watchLoop(dir, ev, w.doneCh)
}

func (w *WindowsNotificationWatcher) Stop() {
	w.mu.Lock()
	if !w.running {
		w.mu.Unlock()
		return
	}
	w.running = false
	ev := w.stopEvent
	done := w.doneCh
	w.stopEvent = 0
	w.mu.Unlock()

	if ev != 0 {
		_, _, _ = procSetEvent.Call(ev)
	}
	if done != nil {
		select {
		case <-done:
		case <-time.After(1500 * time.Millisecond):
		}
	}
	if ev != 0 {
		_, _, _ = procCloseHandle.Call(ev)
	}
}

func (w *WindowsNotificationWatcher) watchLoop(dir string, stopEv uintptr, done chan struct{}) {
	defer close(done)

	dirU16, err := syscall.UTF16PtrFromString(dir)
	if err != nil {
		return
	}
	flags := uintptr(fileNotifyChangeFileName | fileNotifyChangeSize | fileNotifyChangeLastWrite)
	changeH, _, _ := procFindFirstChangeNotifW.Call(uintptr(unsafe.Pointer(dirU16)), 0, flags)
	if changeH == 0 || changeH == invalidHandleValue {
		return
	}
	defer procFindCloseChangeNotif.Call(changeH)

	handles := [2]uintptr{stopEv, changeH}
	for {
		r, _, _ := procWaitForMultipleObjs.Call(2, uintptr(unsafe.Pointer(&handles[0])), 0, waitInfinite)
		if r == waitObject0 {
			// Stop event signaled
			return
		}
		if r != waitObject0+1 {
			return
		}
		// Coalesce burst WAL writes from Windows Notification Platform (~120ms),
		// then re-arm kernel watch BEFORE querying SQLite so concurrent toasts are never missed.
		time.Sleep(120 * time.Millisecond)
		ok, _, _ := procFindNextChangeNotif.Call(changeH)
		w.drainNewNotifications()
		if ok == 0 {
			return
		}
	}
}

func (w *WindowsNotificationWatcher) drainNewNotifications() {
	w.mu.Lock()
	after := w.lastOrder
	w.mu.Unlock()

	rows, currentMax, err := queryNewToastsSince(after)
	if err != nil {
		return
	}
	if currentMax < after {
		w.mu.Lock()
		w.lastOrder = currentMax
		w.mu.Unlock()
		return
	}

	newLast := after
	hasClients := w.hub != nil && w.hub.ClientCount() > 0
	for _, row := range rows {
		if row.Order > newLast {
			newLast = row.Order
		}
		if !hasClients || !w.cfgStore.IsNotifyAppAllowed(row.PrimaryID) {
			continue
		}
		title, body := ParseToastXML(row.Payload)
		if title == "" && body == "" {
			continue
		}
		appName := ResolveFriendlyAppName(row.PrimaryID, row.DisplayName)
		if title == "" {
			title = appName
		}
		ts := windowsFiletimeToUnixMs(row.ArrivalTime)
		if ts <= 0 {
			ts = time.Now().UnixMilli()
		}
		w.hub.Publish(PcNotificationEvent{
			ID:          row.Order,
			AppID:       row.PrimaryID,
			AppName:     appName,
			Title:       title,
			Body:        body,
			TimestampMs: ts,
		})
	}

	if newLast > after {
		w.mu.Lock()
		if newLast > w.lastOrder {
			w.lastOrder = newLast
		}
		w.mu.Unlock()
	}
}
