package main

import (
	"flag"
	"fmt"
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

	udpConn, _ := StartDiscoveryResponder(cfgStore)
	if udpConn != nil {
		defer udpConn.Close()
	}

	httpSrv := &http.Server{
		Addr:              fmt.Sprintf(":%d", cfg.Port),
		Handler:           bridge.Handler(),
		ReadHeaderTimeout: 3 * time.Second,
	}
	go func() {
		if err := httpSrv.ListenAndServe(); err != nil && err != http.ErrServerClosed {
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
