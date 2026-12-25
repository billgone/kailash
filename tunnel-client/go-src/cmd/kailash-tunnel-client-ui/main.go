package main

import (
	"flag"
	"log"
	"os"

	"github.com/billgone/kailash/tunnel-client/internal/i18n"
	"github.com/billgone/kailash/tunnel-client/internal/tray"
	"github.com/egoist/mygo"
)

var version = "dev"

func main() {
	if err := os.Setenv("MYGO_GPU", "0"); err != nil {
		log.Fatal(err)
	}

	noTray := flag.Bool("no-tray", false, i18n.Tr("show the config window only, without the tray icon; exit when the window closes"))
	flag.Parse()
	if flag.NArg() != 0 {
		flag.Usage()
		os.Exit(2)
	}

	watcher, err := tray.NewProcessWatcher()
	if err != nil {
		log.Fatal(err)
	}
	app := tray.NewApp(
		tray.NewStatusSource(watcher, tray.Backoff{}),
		&tray.Client{Run: &tray.ExecRunner{CLIPath: watcher.CLIPath}}, version, *noTray,
	)

	mygo.App.SetName("Kailash Tunnel Client")
	mygo.App.SetActivationPolicy(mygo.ActivationPolicyAccessory)
	mygo.App.OnBeforeQuit(app.BeforeQuit)
	if !*noTray {
		if !mygo.App.RequestSingleInstanceLock() {
			return
		}
		mygo.App.OnSecondInstance(app.SecondInstance)
		mygo.App.OnWindowAllClosed(app.WindowAllClosed)
	}
	mygo.App.WhenReady(app.Ready)
	runErr := mygo.App.Run()
	app.Wait()
	if runErr != nil {
		log.Fatal(runErr)
	}
}
