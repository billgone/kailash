package tray

import (
	"context"
	"log"
	"os"
	"path/filepath"
	"runtime"
	"strconv"
	"strings"
	"sync"

	"github.com/egoist/mygo"
	"github.com/egoist/mygo/ui"
	"github.com/billgone/kailash/tunnel-client/internal/i18n"
)

const (
	statusItemID  = "status"
	toggleItemID  = "toggle"
	restartItemID = "restart"
	configItemID  = "config"
	logsItemID    = "logs"
	aboutItemID   = "about"
	quitItemID    = "quit"
)

type MenuModel struct {
	Color            Color
	StatusText       string
	StatusEnabled    bool
	DeniedDials      string
	StartStopLabel   string
	StartStopStop    bool
	ServiceUnknown   bool
	StartStopEnabled bool
	RestartEnabled   bool
	ConfigEnabled    bool
	LogsEnabled      bool
	AboutEnabled     bool
	QuitEnabled      bool
}

type appUpdate struct {
	Menu       MenuModel
	Notice     string
	Notify     bool
	OpenConfig bool
}

type appPresenter struct {
	mu             sync.Mutex
	status         Status
	color          Color
	statusText     string
	available      bool
	unavailable    bool
	tooNew         bool
	lastNotice     string
	firstStatus    bool
	controlPending bool
	clientVersion  string
	chiselVersion  string
	user           string
	passwordSet    bool
	diagnostic     string
	lastFailure    string
}

func newAppPresenter() *appPresenter {
	return &appPresenter{
		color:       Yellow,
		statusText:  i18n.Tr("Reading status"),
		firstStatus: true,
	}
}

func (p *appPresenter) menu() MenuModel {
	p.mu.Lock()
	defer p.mu.Unlock()
	return p.menuLocked()
}

func (p *appPresenter) menuLocked() MenuModel {
	m := MenuModel{
		Color:            p.color,
		StatusText:       p.statusText,
		StatusEnabled:    false,
		StartStopLabel:   i18n.Tr("Start"),
		StartStopEnabled: p.available && !p.tooNew && !p.controlPending,
		RestartEnabled:   p.available && !p.tooNew && !p.controlPending,
		ConfigEnabled:    true,
		LogsEnabled:      true,
		AboutEnabled:     true,
		QuitEnabled:      true,
	}
	switch p.status.ServiceState {
	case "running":
		m.StartStopLabel = i18n.Tr("Stop")
		m.StartStopStop = true
	case "unknown":

		m.StartStopLabel = i18n.Tr("Start / Stop")
		m.ServiceUnknown = true
		m.StartStopEnabled = false
	}
	if p.status.DeniedDials > 0 {
		m.DeniedDials = i18n.Trf("Denied %d", p.status.DeniedDials)
	}
	return m
}

func (p *appPresenter) setNotice(text string) (string, bool) {
	if text == "" {
		p.lastNotice = ""
		return "", false
	}
	if text == p.lastNotice {
		return text, false
	}
	p.lastNotice = text
	return text, true
}

func (p *appPresenter) finish(update appUpdate) appUpdate {
	update.Menu = p.menuLocked()
	return update
}

func (p *appPresenter) observeStatus(s Status) appUpdate {
	p.mu.Lock()
	defer p.mu.Unlock()
	d := Decide(s)
	p.status, p.color, p.statusText = s, d.Color, d.StatusText
	p.available, p.unavailable, p.tooNew = true, false, false
	notice, notify := p.setNotice(d.Notice)
	openConfig := p.firstStatus && s.ConfigState == "missing"
	p.firstStatus = false
	p.clientVersion = s.ClientVersion
	p.chiselVersion = s.ChiselVersion
	p.user = s.User
	p.passwordSet = s.PasswordSet
	return p.finish(appUpdate{Notice: notice, Notify: notify, OpenConfig: openConfig})
}

func (p *appPresenter) observeAvailability(event AvailabilityEvent) appUpdate {
	p.mu.Lock()
	defer p.mu.Unlock()
	if !event.Available && event.Err != nil {
		p.diagnostic = event.Err.Error()
	}

	if p.tooNew {
		return p.finish(appUpdate{})
	}
	if event.Available {
		p.available = true
		if p.unavailable {
			p.color = Yellow
			p.statusText = i18n.Tr("Reading status")
			p.setNotice("")
		}
		p.unavailable = false
		return p.finish(appUpdate{})
	}
	p.available, p.color, p.statusText, p.unavailable = false, Red, i18n.Tr("Status unavailable"), true
	notice, notify := p.setNotice(i18n.Tr("Status unavailable"))
	return p.finish(appUpdate{Notice: notice, Notify: notify})
}

func (p *appPresenter) observeCLITooNew(error) appUpdate {
	p.mu.Lock()
	defer p.mu.Unlock()
	p.available, p.unavailable, p.tooNew = true, false, true
	p.color, p.statusText = Yellow, i18n.Tr("CLI is too new, the tray needs an update")
	notice, notify := p.setNotice(i18n.Tr("CLI is too new, the tray needs an update"))
	return p.finish(appUpdate{Notice: notice, Notify: notify})
}

func (p *appPresenter) shouldNotifyFailure(text string) bool {
	p.mu.Lock()
	defer p.mu.Unlock()
	if text == p.lastFailure {
		return false
	}
	p.lastFailure = text
	return true
}

func (p *appPresenter) clearFailure() {
	p.mu.Lock()
	p.lastFailure = ""
	p.mu.Unlock()
}

func (p *appPresenter) setControlPending(pending bool) {
	p.mu.Lock()
	defer p.mu.Unlock()
	p.controlPending = pending
}

func (p *appPresenter) peekEndpoint() (server string, socksPort int, ok bool) {
	p.mu.Lock()
	defer p.mu.Unlock()
	if p.status.Server == "" {
		return "", 0, false
	}
	return p.status.Server, p.status.SocksPort, true
}

func (p *appPresenter) peekAccount() (server string, socksPort int, user string, passwordSet bool, ok bool) {
	p.mu.Lock()
	defer p.mu.Unlock()
	if p.status.Server == "" {
		return "", 0, "", false, false
	}
	return p.status.Server, p.status.SocksPort, p.status.User, p.status.PasswordSet, true
}

func (p *appPresenter) aboutText(trayVersion string) string {
	p.mu.Lock()
	defer p.mu.Unlock()
	clientVersion := p.clientVersion
	if clientVersion == "" {
		clientVersion = i18n.Tr("Unknown")
	}
	text := i18n.Trf("Kailash Tunnel Client\ntray version: %s\nCLI version: %s", trayVersion, clientVersion)
	if p.chiselVersion == "" {
		p.chiselVersion = i18n.Tr("Unknown")
	}
	text += i18n.Trf("\nchisel version: %s", p.chiselVersion)
	text += "\n"
	text += i18n.Tr("chisel is MIT-licensed; see chisel-LICENSE.txt in the install folder")
	if p.diagnostic != "" {
		text += i18n.Trf("\nrecent status diagnostic: %s", p.diagnostic)
	}
	return text
}

type App struct {
	source   *StatusSource
	client   *Client
	version  string
	noTray   bool
	quitting bool

	ctx     *ui.Context
	runCtx  context.Context
	tray    *mygo.Tray
	menu    *mygo.Menu
	window  *mygo.Window
	view    *ConfigView
	items   map[string]*mygo.MenuItem
	present *appPresenter
	cancel  context.CancelFunc

	workers   sync.WaitGroup
	controlMu sync.Mutex
	controlWG sync.WaitGroup
	waiting   bool
	notifyFn  func(string)
	openPath  func(string) error
}

func NewApp(source *StatusSource, client *Client, version string, noTray bool) *App {
	ctx, cancel := context.WithCancel(context.Background())
	return &App{
		source: source, client: client, version: version, noTray: noTray,
		view: NewConfigView(client), present: newAppPresenter(), runCtx: ctx, cancel: cancel,
	}
}

func (a *App) BeforeQuit(*mygo.QuitEvent) {
	a.controlMu.Lock()
	a.quitting = true
	a.controlMu.Unlock()
	a.cancel()
	a.view.Close()
}

func (a *App) isQuitting() bool {
	a.controlMu.Lock()
	defer a.controlMu.Unlock()
	return a.quitting
}

func (a *App) Wait() {
	a.controlMu.Lock()
	a.waiting = true
	a.quitting = true
	a.controlMu.Unlock()
	a.cancel()
	a.view.Close()
	a.workers.Wait()
	a.controlWG.Wait()
	a.view.Wait()
}

func (a *App) startWorkers() {
	a.workers.Add(2)
	go func() {
		defer a.workers.Done()
		a.source.Run(a.runCtx)
	}()
	go func() {
		defer a.workers.Done()
		a.watchUpdates()
	}()
}

func (a *App) WindowAllClosed() {}

func (a *App) SecondInstance([]string, string) {
	a.showConfig()
}

func (a *App) Ready() {
	a.window = mygo.NewWindow(mygo.WindowOptions{
		Title: "Kailash Tunnel Client", Width: 640, Height: 560,

		MinWidth: 640, MinHeight: 560, MaxWidth: 640, MaxHeight: 560,
		Hidden: true, Content: ui.View(a.view.view),
	})

	a.ctx = a.view.ctx
	a.window.OnClose(func(event *mygo.CloseEvent) {
		if !a.isQuitting() && !a.noTray {
			event.PreventDefault()
			a.window.Hide()
		}
	})
	a.menu = mygo.NewMenu([]*mygo.MenuItem{
		{ID: statusItemID, Label: i18n.Tr("Reading status"), Disabled: true},
		mygo.Separator(),
		{ID: configItemID, Label: i18n.Tr("Settings…"), Click: a.clickConfig},
		{ID: toggleItemID, Label: i18n.Tr("Start"), Disabled: true, Click: a.clickToggle},
		{ID: restartItemID, Label: i18n.Tr("Restart"), Disabled: true, Click: a.clickRestart},
		mygo.Separator(),
		{ID: logsItemID, Label: i18n.Tr("View Logs"), Click: a.clickLogs},
		{ID: aboutItemID, Label: i18n.Tr("About"), Click: a.clickAbout},
		mygo.Separator(),
		{ID: quitItemID, Label: i18n.Tr("Quit"), Click: func(*mygo.MenuItem, *mygo.Window) { mygo.App.Quit() }},
	})
	a.items = make(map[string]*mygo.MenuItem)
	if !a.noTray {
		tray, err := mygo.NewTray(mygo.TrayOptions{
			ID: "status", Icon: IconFor(Yellow), IconIsTemplate: false,
			ToolTip: "Kailash Tunnel Client", Menu: a.menu,
		})
		if err != nil {
			log.Print(i18n.Trf("Failed to create the tray: %v", err))
			mygo.App.Quit()
			return
		}
		a.tray = tray
		for _, item := range a.menu.Items() {
			if item.ID != "" {
				a.items[item.ID] = item
			}
		}
	}
	if a.noTray {
		a.showConfig()
	}
	a.startWorkers()
}

func (a *App) watchUpdates() {
	for {
		select {
		case event, ok := <-a.source.Events:
			if !ok {
				return
			}
			var update appUpdate
			switch event.Kind {
			case SourceEventStatus:
				update = a.present.observeStatus(event.Status)
			case SourceEventAvailability:
				if !event.Availability.Available && event.Availability.Err != nil {
					log.Print(i18n.Trf("Status channel unavailable; latest diagnostic: %v", event.Availability.Err))
				}
				update = a.present.observeAvailability(event.Availability)
			case SourceEventCLITooNew:
				update = a.present.observeCLITooNew(event.Err)
			default:
				log.Print(i18n.Trf("Ignoring unknown status event type %d", event.Kind))
				continue
			}
			a.postUpdate(update)
		case <-a.runCtx.Done():
			return
		}
	}
}

func (a *App) clickConfig(*mygo.MenuItem, *mygo.Window) { a.showConfig() }

func (a *App) prefillFromStatus() {
	server, socksPort, user, passwordSet, ok := a.present.peekAccount()
	if !ok {
		return
	}
	if a.view.Server.Get() == "" {
		a.view.Server.Set(server)
	}
	if a.view.User.Get() == "" {
		a.view.User.Set(user)
	}
	if a.view.SocksPort.Get() == "" {
		a.view.SocksPort.Set(strconv.Itoa(socksPort))
	}
	if a.view.PasswordHint.Get() == "" {
		if passwordSet {
			a.view.PasswordHint.Set(i18n.Tr("A saved password exists; leave this empty to keep it"))
		} else {
			a.view.PasswordHint.Set(i18n.Tr("No password saved yet"))
		}
	}
}

func (a *App) showConfig() {
	a.prefillFromStatus()
	a.prefillAutostart()
	if a.window == nil {
		return
	}
	a.window.Restore()
	a.window.Show()
	a.window.Focus()
}

func (a *App) prefillAutostart() {
	a.controlMu.Lock()
	if a.quitting || a.waiting {
		a.controlMu.Unlock()
		return
	}
	seq := a.view.beginAutostartQuery()
	if seq == 0 {
		a.controlMu.Unlock()
		return
	}
	a.controlWG.Add(1)
	a.controlMu.Unlock()
	go func() {
		defer a.controlWG.Done()
		enabled, err := a.client.AutostartEnabled()
		a.postToUI(func() { a.view.applyAutostartQuery(seq, enabled) })
		if err != nil {
			log.Print(i18n.Trf("failed to query launch-at-login state: %v", err))
		}
	}()
}

func (a *App) clickToggle(_ *mygo.MenuItem, _ *mygo.Window) {
	if a.present.menu().StartStopStop {
		a.runControl("stop", controlTexts{
			pending: i18n.Tr("Stopping…"),
			done:    i18n.Tr("Stop completed"),
			failed:  i18n.Tr("Stop failed: "),
		}, a.client.Stop)
	} else {
		a.runControl("start", controlTexts{
			pending: i18n.Tr("Starting…"),
			done:    i18n.Tr("Start completed"),
			failed:  i18n.Tr("Start failed: "),
		}, a.client.Start)
	}
}

func (a *App) clickRestart(*mygo.MenuItem, *mygo.Window) {
	a.runControl("restart", controlTexts{
		pending: i18n.Tr("Restarting…"),
		done:    i18n.Tr("Restart completed"),
		failed:  i18n.Tr("Restart failed: "),
	}, a.client.Restart)
}

type controlTexts struct {
	pending string
	done    string
	failed  string
}

func (a *App) runControl(command string, texts controlTexts, run func() error) {
	a.controlMu.Lock()
	if a.quitting || a.waiting {
		a.controlMu.Unlock()
		return
	}
	a.controlWG.Add(1)
	a.controlMu.Unlock()
	if a.present.menu().ServiceUnknown && command != "restart" {
		a.controlWG.Done()
		return
	}
	a.present.setControlPending(true)
	a.applyMenu(a.present.menu())
	a.postStatus(texts.pending)
	go func() {
		defer a.controlWG.Done()
		err := run()
		a.postToUI(func() {
			a.present.setControlPending(false)
			a.applyMenu(a.present.menu())
			if err != nil {
				a.reportFailure(texts.failed + err.Error())
			} else {
				a.present.clearFailure()
				a.view.Status.Set(texts.done)
			}
		})
	}()
}

func (a *App) reportFailure(text string) {
	a.view.Status.Set(text)
	a.showConfig()
	if a.present.shouldNotifyFailure(text) {
		go a.notify(text)
	}
}

func (a *App) postStatus(text string) {
	a.postToUI(func() { a.view.Status.Set(text) })
}

func (a *App) clickLogs(*mygo.MenuItem, *mygo.Window) {
	path, err := clientLogPath()
	if err != nil {
		a.reportFailure(err.Error())
		return
	}
	open := a.openPath
	if open == nil {
		open = mygo.Shell.OpenPath
	}
	if err := open(path); err != nil {
		a.reportFailure(i18n.Trf("failed to open log %s: %v", path, err))
		return
	}
	a.present.clearFailure()
}

func (a *App) clickAbout(*mygo.MenuItem, *mygo.Window) {
	go func() {
		_, err := mygo.Dialog.Message(mygo.MessageOptions{
			Title:   i18n.Tr("About Kailash Tunnel Client"),
			Message: a.present.aboutText(a.version),
			Buttons: []string{i18n.Tr("OK")},
		})
		if err != nil {
			log.Print(i18n.Trf("Failed to show the About dialog: %v", err))
		}
	}()
}

func (a *App) applyMenu(m MenuModel) {
	if a.noTray {
		return
	}
	if a.tray != nil {
		if err := a.tray.SetIcon(IconFor(m.Color), false); err != nil {
			log.Print(i18n.Trf("Failed to update the tray icon: %v", err))
		}
		a.tray.SetToolTip("Kailash Tunnel Client — " + m.StatusText)
	}
	a.items[statusItemID].SetLabel(m.StatusText)
	a.items[statusItemID].SetEnabled(m.StatusEnabled)
	a.items[statusItemID].SetBadge(m.DeniedDials)
	a.items[toggleItemID].SetLabel(m.StartStopLabel)
	a.items[toggleItemID].SetEnabled(m.StartStopEnabled)
	a.items[restartItemID].SetEnabled(m.RestartEnabled)
	a.items[configItemID].SetEnabled(m.ConfigEnabled)
	a.items[logsItemID].SetEnabled(m.LogsEnabled)
	a.items[aboutItemID].SetEnabled(m.AboutEnabled)
	a.items[quitItemID].SetEnabled(m.QuitEnabled)
}

func (a *App) postUpdate(update appUpdate) {
	a.postToUI(func() {
		a.applyMenu(update.Menu)
		if update.OpenConfig {
			a.showConfig()
		}
		if update.Notify && update.Notice != "" {
			go a.notify(update.Notice)
		}
	})
}

func (a *App) postToUI(fn func()) {
	if a.window != nil {
		a.window.Update(fn)
		return
	}
	if a.ctx != nil {
		a.ctx.Post(fn)
	}
}

func (a *App) notify(body string) {
	if a.notifyFn != nil {
		a.notifyFn(body)
		return
	}
	notification := mygo.NewNotification(mygo.NotificationOptions{
		ID: "status", Title: "Kailash Tunnel Client", Body: body,
	})
	if err := notification.ShowContext(a.runCtx); err != nil && a.runCtx.Err() == nil {
		log.Print(i18n.Trf("Failed to show the status notification: %v", err))
	}
}

func clientLogPathFor(goos, home, localAppData string) string {
	switch goos {
	case "linux":
		if home == "" {
			return ""
		}
		return filepath.Join(home, ".local", "state", "kailash-tunnel-client", "client.log")
	case "darwin":
		if home == "" {
			return ""
		}
		return filepath.Join(home, "Library", "Logs", "kailash-tunnel-client", "client.log")
	case "windows":
		if localAppData == "" {
			return ""
		}
		return filepath.Join(localAppData, "Kailash Tunnel Client", "client.log")
	default:
		return ""
	}
}

func clientLogPathForExecutable(goos, home, localAppData, executable string) string {
	if goos == "linux" {
		systemDir := filepath.FromSlash("/usr/lib/kailash-tunnel-client") + string(filepath.Separator)
		if strings.HasPrefix(filepath.Clean(executable), systemDir) {
			return filepath.FromSlash("/var/log/kailash-tunnel-client/client.log")
		}
	}
	return clientLogPathFor(goos, home, localAppData)
}

func clientLogPath() (string, error) {
	executable, err := os.Executable()
	if err != nil {
		return "", i18n.Errorf("get tray executable path: %w", err)
	}
	home, err := os.UserHomeDir()
	if err != nil {
		return "", i18n.Errorf("get user home directory: %w", err)
	}
	path := clientLogPathForExecutable(runtime.GOOS, home, os.Getenv("LOCALAPPDATA"), executable)
	if path == "" {
		return "", i18n.Errorf("no conventional log path on this platform")
	}
	return path, nil
}
