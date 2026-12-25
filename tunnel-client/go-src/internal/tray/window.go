package tray

import (
	"strconv"
	"strings"
	"sync"

	"github.com/billgone/kailash/tunnel-client/internal/i18n"
	"github.com/egoist/mygo/style"
	"github.com/egoist/mygo/ui"
)

type ConfigClient interface {
	Configure(ConfigureInput) (ConfigureResult, error)
	Check(ConfigureInput) (CheckResult, error)
	AutostartEnabled() (bool, error)
	SetAutostart(on bool) error
}

type ConfigView struct {
	client       ConfigClient
	Server       *ui.Signal[string]
	User         *ui.Signal[string]
	Password     *ui.Signal[string]
	SocksPort    *ui.Signal[string]
	ExtraDials   *ui.Signal[string]
	Autostart    *ui.Signal[bool]
	Status       *ui.Signal[string]
	Saving       *ui.Signal[bool]
	PasswordHint *ui.Signal[string]

	ctx *ui.Context

	autostartSeq int

	mu     sync.Mutex
	closed bool
	wg     sync.WaitGroup
}

func NewConfigView(client ConfigClient) *ConfigView {
	return &ConfigView{
		client:       client,
		Server:       ui.NewSignal(""),
		User:         ui.NewSignal(""),
		Password:     ui.NewSignal(""),
		SocksPort:    ui.NewSignal(""),
		ExtraDials:   ui.NewSignal(""),
		Autostart:    ui.NewSignal(false),
		Status:       ui.NewSignal(i18n.Tr("Enter connection information")),
		Saving:       ui.NewSignal(false),
		PasswordHint: ui.NewSignal(""),
	}
}

func (v *ConfigView) view() {
	v.ctx = ui.Current()
	ui.Column().Style(
		style.Width(style.Fill), style.Height(style.Fill),
		style.Padding(20), style.Gap(12),
	).Children(func() {
		ui.Text("Kailash Tunnel Client").Style(style.FontSize(20), style.FontWeight(style.Bold))
		labeledInput(i18n.Tr("Server"), v.Server, false)
		labeledInput(i18n.Tr("User name"), v.User, false)
		labeledInput(i18n.Tr("Password"), v.Password, true)
		ui.Text(v.PasswordHint).Style(style.Gap(4))
		labeledInput(i18n.Tr("SOCKS port"), v.SocksPort, false)
		labeledInput(i18n.Tr("Extra allowed targets"), v.ExtraDials, false)
		ui.Text(i18n.Tr("Beyond loopback (127.0.0.1, ::1), destinations the tunnel may connect to; add more here if needed, e.g. 192.168.1.20:8080, separated by commas")).Style(style.Gap(8))
		v.autostartRow()
		ui.Text(v.Status).Style(style.Gap(8))
		ui.Row().Style(style.Gap(12), style.Align(style.End)).Children(func() {
			ui.Button(i18n.Tr("Test Connection")).Disabled(func() bool { return v.Saving.Get() }).OnClick(v.testConnection)
			ui.PrimaryButton(i18n.Tr("Save")).Disabled(func() bool { return v.Saving.Get() }).OnClick(v.save)
		})
	})
}

func labeledInput(label string, value *ui.Signal[string], password bool) {
	ui.Row().Style(style.Gap(12), style.Align(style.Center)).Children(func() {
		caption := ui.Text(label).Style(style.Width(120))
		ui.TextInput(value).Password(password).LabelledBy(caption).Style(style.Width(style.Fill))
	})
}

func (v *ConfigView) autostartRow() {
	ui.Row().Style(style.Gap(12), style.Align(style.Center)).Children(func() {
		ui.Toggle(v.Autostart, i18n.Tr("Launch at login")).OnChange(v.autostartChanged)
	})
}

func (v *ConfigView) autostartChanged() {
	on := v.Autostart.Get()
	if !v.tryBeginAutostart() {
		v.Autostart.Set(!on)
		return
	}
	v.autostartSeq++
	seq := v.autostartSeq
	go func() {
		defer v.finish()
		err := v.client.SetAutostart(on)
		v.ctx.Post(func() {
			defer v.complete()
			if seq != v.autostartSeq {
				return
			}
			if err != nil {
				v.Autostart.Set(!on)
				v.setError(i18n.Tr("Failed to change launch-at-login: "), err, "")
			}
		})
	}()
}

func (v *ConfigView) tryBeginAutostart() bool {
	if v.Saving.Get() {
		return false
	}
	v.mu.Lock()
	defer v.mu.Unlock()
	if v.closed {
		return false
	}
	v.wg.Add(1)
	v.Saving.Set(true)
	return true
}

func (v *ConfigView) beginAutostartQuery() int {
	if v.Saving.Get() {
		return 0
	}
	v.autostartSeq++
	return v.autostartSeq
}

func (v *ConfigView) applyAutostartQuery(seq int, enabled bool) {
	if seq != v.autostartSeq || v.Saving.Get() {
		return
	}
	v.Autostart.Set(enabled)
}

func (v *ConfigView) input() (ConfigureInput, string, error) {
	password := v.Password.Get()
	port, err := parseSocksPort(v.SocksPort.Get())
	if err != nil {
		return ConfigureInput{}, password, err
	}
	return ConfigureInput{
		Server:     v.Server.Get(),
		User:       v.User.Get(),
		Password:   password,
		SocksPort:  port,
		ExtraDials: splitExtraDials(v.ExtraDials.Get()),
	}, password, nil
}

func parseSocksPort(raw string) (int, error) {
	if !isDecimalDigits(raw) {
		return 0, i18n.Errorf("the SOCKS port must be non-empty decimal digits; no spaces, signs or other characters are allowed")
	}
	port, err := strconv.Atoi(raw)
	if err != nil {
		return 0, i18n.Errorf("the SOCKS port must be non-empty decimal digits and within the representable range")
	}
	return port, nil
}

func isDecimalDigits(raw string) bool {
	if raw == "" {
		return false
	}
	for _, char := range raw {
		if char < '0' || char > '9' {
			return false
		}
	}
	return true
}

func splitExtraDials(raw string) []string {
	if strings.TrimSpace(raw) == "" {
		return nil
	}
	items := strings.Split(raw, ",")
	result := make([]string, 0, len(items))
	for _, item := range items {
		if item = strings.TrimSpace(item); item != "" {
			result = append(result, item)
		}
	}
	return result
}

func (v *ConfigView) testConnection() {
	pending, ok := v.tryBegin(i18n.Tr("Testing connection"))
	if !ok {
		return
	}
	go func() {
		defer v.finish()
		result, err := v.client.Check(pending.input)
		v.ctx.Post(func() {
			defer v.complete()
			switch {
			case err != nil:
				v.setError(i18n.Tr("Test connection failed: "), err, pending.password)
			case !result.Valid:
				v.setMessage(i18n.Tr("Invalid configuration: "), result.Error, pending.password)
			case !result.Reachable:
				v.setMessage(i18n.Tr("Cannot reach the server: "), result.Error, pending.password)
			default:
				v.Status.Set(i18n.Tr("Connection OK"))
			}
		})
	}()
}

func (v *ConfigView) save() {
	pending, ok := v.tryBegin(i18n.Tr("Saving"))
	if !ok {
		return
	}
	go func() {
		defer v.finish()
		result, err := v.client.Configure(pending.input)
		v.ctx.Post(func() {
			defer v.complete()
			switch {
			case err != nil:
				v.setError(i18n.Tr("Save failed: "), err, pending.password)
			case result.FailStep == "" && result.ConfigSaved:
				if result.Restarted {
					v.Status.Set(i18n.Tr("Saved and reconnected"))
				} else {
					v.Status.Set(i18n.Tr("Saved; the background program is left stopped"))
				}
			case result.FailStep == "save" && result.ConfigSaved:

				v.setMessage(i18n.Tr("Configuration saved on disk, but a post-save check failed: "), result.Err, pending.password)
			case result.ConfigSaved:
				switch result.FailStep {
				case "running":
					v.setMessage(i18n.Tr("Configuration saved, but the background program state could not be determined: "), result.Err, pending.password)
				case "restart":
					v.setMessage(i18n.Tr("Configuration saved, but the background program did not restart: "), result.Err, pending.password)
				case "confirm":
					v.setMessage(i18n.Tr("Configuration saved, but it could not be confirmed as started: "), result.Err, pending.password)
				default:
					v.setMessage(i18n.Tr("Configuration saved, but the background program did not start: "), result.Err, pending.password)
				}
			case result.FailStep == "validate":
				v.setMessage(i18n.Tr("Invalid configuration: "), result.Err, pending.password)
			default:
				v.setMessage(i18n.Tr("Save failed: "), result.Err, pending.password)
			}
		})
	}()
}

type inputSnapshot struct {
	input    ConfigureInput
	password string
}

func (v *ConfigView) tryBegin(status string) (inputSnapshot, bool) {
	if v.Saving.Get() {
		return inputSnapshot{}, false
	}
	in, password, err := v.input()
	if err != nil {
		v.setError(i18n.Tr("Invalid configuration: "), err, password)
		return inputSnapshot{}, false
	}
	v.mu.Lock()
	if v.closed {
		v.mu.Unlock()
		return inputSnapshot{}, false
	}
	v.wg.Add(1)
	v.mu.Unlock()
	v.Saving.Set(true)
	v.Status.Set(status)
	return inputSnapshot{input: in, password: password}, true
}

func (v *ConfigView) Close() {
	v.mu.Lock()
	v.closed = true
	v.mu.Unlock()
}

func (v *ConfigView) Wait() {
	v.Close()
	v.wg.Wait()
}

func (v *ConfigView) finish() {
	v.wg.Done()
}

func (v *ConfigView) complete() {
	v.Saving.Set(false)
}

func (v *ConfigView) setError(prefix string, err error, password string) {
	v.setMessage(prefix, err.Error(), password)
}

func (v *ConfigView) setMessage(prefix, detail, password string) {
	v.Status.Set(prefix + redact(detail, password))
}
