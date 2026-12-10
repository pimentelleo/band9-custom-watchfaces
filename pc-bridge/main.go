package main

import (
	"flag"
	"fmt"
	"net"
	"net/http"
	"os"
	"os/signal"
	"syscall"
	"time"
)

func main() {
	headless := flag.Bool("headless", false, "Run without Windows system tray icon (CLI mode)")
	testAudio := flag.Bool("test-audio", false, "Verify Windows WASAPI mic mute + master volume and exit")
	enableTeamsAPI := flag.Bool("teams-api", false, "Opt-in legacy Teams local WebSocket API (disabled by default for 0.00% idle CPU)")
	noInstall := flag.Bool("no-install", false, "Run directly from current path without installing to LocalAppData")
	cleanupSrc := flag.String("cleanup-src", "", "Internal: delete previous downloaded installer after handoff")
	flag.Parse()

	audio := NewAudioController()
	if *testAudio {
		vol, errV := audio.GetMasterVolume()
		snap, errM := audio.InspectMics()
		fmt.Printf("WASAPI MasterVolume=%d%% (err=%v) | MicMuted=%v InUse=%v App=%q Active=%d/%d (err=%v) | MACs=%v\n",
			vol, errV, snap.Muted, snap.InUse, snap.ActiveApp, snap.ActiveMicCount, snap.TotalMicCount, errM, getLocalLanMacs())
		if errV != nil && errM != nil {
			os.Exit(1)
		}
		return
	}

	// Self-install/update into %LOCALAPPDATA%\Band9PcBridge\band9-pc-bridge.exe when run from Downloads (GitHub Store)
	if !*headless && !*noInstall {
		if SelfInstallAndRelaunch() {
			return
		}
	}
	if *cleanupSrc != "" {
		CleanupDownloadedInstaller(*cleanupSrc)
	}

	// Cleanly replace any older running Band 9 PC Bridge instance before binding ports / tray icon
	ReplacePreviousInstance()
	defer CleanupPidFile()

	cfgStore, err := LoadConfigStore("")
	if err != nil {
		fmt.Fprintf(os.Stderr, "config error: %v\n", err)
		os.Exit(1)
	}
	cfg := cfgStore.Get()

	teams := NewTeamsClient(cfgStore, NotifyTrayUpdated)
	if *enableTeamsAPI {
		teams.Start()
		defer teams.Stop()
	}

	bridge := NewBridgeServer(cfgStore, audio, teams, NotifyTrayUpdated)

	// Retry UDP + TCP bind briefly in case the replaced instance's sockets are still draining
	var udpConn *net.UDPConn
	for i := 0; i < 10; i++ {
		udpConn, err = StartDiscoveryResponder(cfgStore)
		if err == nil {
			break
		}
		time.Sleep(150 * time.Millisecond)
	}
	if udpConn != nil {
		defer udpConn.Close()
	}

	var ln net.Listener
	addr := fmt.Sprintf(":%d", cfg.Port)
	for i := 0; i < 12; i++ {
		ln, err = net.Listen("tcp", addr)
		if err == nil {
			break
		}
		time.Sleep(150 * time.Millisecond)
	}
	if err != nil {
		fmt.Fprintf(os.Stderr, "failed to bind %s: %v\n", addr, err)
		os.Exit(1)
	}

	httpSrv := &http.Server{
		Handler:           bridge.Handler(),
		ReadHeaderTimeout: 3 * time.Second,
	}
	go func() {
		if err := httpSrv.Serve(ln); err != nil && err != http.ErrServerClosed {
			fmt.Fprintf(os.Stderr, "HTTP server error: %v\n", err)
		}
	}()
	defer httpSrv.Close()

	if *headless {
		fmt.Printf("Band 9 PC Bridge v%s listening on :%d | PIN=%s | IPs=%v\n",
			AppVersion, cfg.Port, cfg.Pin, getLocalLanIPs())
		ch := make(chan os.Signal, 1)
		signal.Notify(ch, syscall.SIGINT, syscall.SIGTERM)
		<-ch
		return
	}

	_ = RunTrayLoop(bridge)
}
