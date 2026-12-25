//go:build linux

package svc

import (
	"strings"

	"github.com/billgone/kailash/tunnel-client/internal/i18n"
)

const UnitName = "kailash-tunnel-client.service"

type systemdCore struct {
	run cmdRunner

	scope []string
}

func (m *systemdCore) systemctl(sub string, args ...string) (int, string, error) {
	full := make([]string, 0, len(m.scope)+1+len(args))
	full = append(full, m.scope...)
	full = append(full, sub)
	full = append(full, args...)
	return m.run(CallTimeout, "systemctl", full...)
}

var enabledStateWords = map[string]bool{
	"enabled": true, "enabled-runtime": true,
	"linked": true, "linked-runtime": true,
	"alias":  true,
	"masked": true, "masked-runtime": true,
	"static": true, "indirect": true,
	"disabled":  true,
	"generated": true, "transient": true,
	"bad": true,
}

func (m *systemdCore) enabledState() (state string, exists bool, err error) {
	code, out, err := m.systemctl("is-enabled", UnitName)
	if err != nil {
		return "", false, err
	}
	s := strings.TrimSpace(out)
	if enabledStateWords[s] {
		return s, true, nil
	}
	if code != 0 && strings.Contains(out, "Failed to get unit file state") {
		return "", false, nil
	}
	return "", false, i18n.Errorf("systemctl is-enabled returned unreadable output (exit code %d): %s", code, firstLine(out))
}

func (m *systemdCore) Running() (bool, error) {
	_, exists, err := m.enabledState()
	if err != nil {
		return false, err
	}
	if !exists {
		return false, i18n.Errorf("%w: %s (not installed yet?)", ErrUnitMissing, UnitName)
	}
	code, _, err := m.systemctl("is-active", UnitName)
	if err != nil {
		return false, err
	}
	return code == 0, nil
}

func (m *systemdCore) Enabled() (bool, error) {
	state, exists, err := m.enabledState()
	if err != nil {
		return false, err
	}
	if !exists {
		return false, nil
	}
	return state == "enabled", nil
}

func (m *systemdCore) SetAutostart(on bool) error {
	_, exists, err := m.enabledState()
	if err != nil {
		return i18n.Errorf("cannot verify whether the unit exists: %w", err)
	}
	if !exists {
		return i18n.Errorf("cannot change autostart: %w (not installed yet?)", ErrUnitMissing)
	}
	if on {
		if err := m.runOK("enable"); err != nil {
			return i18n.Errorf("failed to enable unit: %w", err)
		}
		return nil
	}
	if err := m.runOK("disable"); err != nil {
		return i18n.Errorf("failed to disable autostart: %w", err)
	}
	return nil
}

func (m *systemdCore) Start() error {
	if err := m.runOK("enable"); err != nil {
		return i18n.Errorf("failed to enable unit: %w", err)
	}
	if err := m.runOK("start"); err != nil {
		return i18n.Errorf("failed to start unit: %w", err)
	}
	return nil
}

func (m *systemdCore) Stop() error {
	_, exists, err := m.enabledState()
	if err != nil {
		return i18n.Errorf("cannot verify whether the unit exists: %w", err)
	}
	if !exists {
		return nil
	}
	if err := m.runOK("stop"); err != nil {
		return i18n.Errorf("failed to stop unit: %w", err)
	}
	if err := m.runOK("disable"); err != nil {
		return i18n.Errorf("failed to disable autostart: %w", err)
	}
	return nil
}

func (m *systemdCore) runOK(sub string) error {
	code, out, err := m.systemctl(sub, UnitName)
	if err != nil {
		return err
	}
	if code != 0 {
		return i18n.Errorf("%s exit code %d: %s", sub, code, strings.TrimSpace(out))
	}
	return nil
}

func (m *systemdCore) Restart() error {
	if err := m.Stop(); err != nil {
		return i18n.Errorf("restart: stop failed: %w", err)
	}
	if err := m.Start(); err != nil {
		return i18n.Errorf("restart: start failed: %w", err)
	}
	return nil
}

func firstLine(out string) string {
	if i := strings.IndexByte(out, '\n'); i >= 0 {
		return strings.TrimSpace(out[:i])
	}
	return strings.TrimSpace(out)
}
