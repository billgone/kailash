//go:build darwin

package svc

import (
	"fmt"
	"os"
	"path/filepath"
	"strings"
	"time"

	"github.com/billgone/kailash/tunnel-client/internal/config"
	"github.com/billgone/kailash/tunnel-client/internal/i18n"
	"github.com/billgone/kailash/tunnel-client/internal/runstate"
)

const (
	LaunchdLabel = "com.wxcount.kailash-tunnel-client"

	LaunchdUILabel = "com.wxcount.kailash-tunnel-client-ui"
)

func LaunchAgentsPlistPath(home, label string) string {
	return filepath.Join(home, "Library", "LaunchAgents", label+".plist")
}

func LaunchdServiceTarget(uid int, label string) string {
	return fmt.Sprintf("gui/%d/%s", uid, label)
}

type launchdManager struct {
	run cmdRunner

	uid int

	label       string
	plistPath   string
	uiPlistPath string
	stateDir    string
	cliPath     string
	chiselPath  string
}

func newLaunchd(l config.Layout) *launchdManager {
	return &launchdManager{
		run:         RunCommand,
		uid:         os.Getuid(),
		label:       LaunchdLabel,
		plistPath:   LaunchAgentsPlistPath(l.Home, LaunchdLabel),
		uiPlistPath: LaunchAgentsPlistPath(l.Home, LaunchdUILabel),
		stateDir:    l.StateDir,
		cliPath:     l.CLIPath(),
		chiselPath:  l.ChiselPath,
	}
}

var _ Manager = (*launchdManager)(nil)

func (m *launchdManager) CanControl() (bool, error) {
	return true, nil
}

func (m *launchdManager) launchctl(sub string, args ...string) (int, string, error) {
	return m.run(CallTimeout, "launchctl", append([]string{sub}, args...)...)
}

func (m *launchdManager) runOK(sub string, args ...string) error {
	code, out, err := m.launchctl(sub, args...)
	if err != nil {
		return err
	}
	if code != 0 {
		return i18n.Errorf("launchctl %s exit code %d: %s", sub, code, strings.TrimSpace(out))
	}
	return nil
}

func (m *launchdManager) plistInstalled() (bool, error) {
	return plistExistsAt(m.plistPath)
}

func plistExistsAt(path string) (bool, error) {
	_, err := os.Stat(path)
	switch {
	case err == nil:
		return true, nil
	case os.IsNotExist(err):
		return false, nil
	default:
		return false, i18n.Errorf("cannot verify whether plist %s exists: %w", path, err)
	}
}

func (m *launchdManager) Running() (bool, error) {
	installed, err := m.plistInstalled()
	if err != nil {
		return false, err
	}
	if !installed {
		return false, i18n.Errorf("%w: %s (not installed yet?)", ErrUnitMissing, m.label)
	}
	code, _, err := m.launchctl("print", LaunchdServiceTarget(m.uid, m.label))
	if err != nil {
		return false, err
	}
	if code == 0 {
		return true, nil
	}
	pid, err := runstate.ReadPID(m.stateDir)
	if err != nil {
		return false, nil
	}

	return ProcessAliveState(pid, m.cliPath, m.chiselPath) == ProcessRunning, nil
}

func (m *launchdManager) Enabled() (bool, error) {
	bgInstalled, err := plistExistsAt(m.plistPath)
	if err != nil {
		return false, err
	}
	uiInstalled, err := plistExistsAt(m.uiPlistPath)
	if err != nil {
		return false, err
	}
	if !bgInstalled || !uiInstalled {
		return false, nil
	}

	bgDisabled, err := LaunchdLabelDisabled(m.run, m.uid, LaunchdLabel)
	if err != nil || bgDisabled {
		return false, err
	}
	uiDisabled, err := LaunchdLabelDisabled(m.run, m.uid, LaunchdUILabel)
	if err != nil {
		return false, err
	}
	return !uiDisabled, nil
}

func (m *launchdManager) SetAutostart(on bool) error {
	bgInstalled, err := plistExistsAt(m.plistPath)
	if err != nil {
		return err
	}
	uiInstalled, err := plistExistsAt(m.uiPlistPath)
	if err != nil {
		return err
	}
	if !bgInstalled && !uiInstalled {
		return i18n.Errorf("cannot change autostart: %w (not installed yet?)", ErrUnitMissing)
	}
	for _, label := range []string{LaunchdLabel, LaunchdUILabel} {
		sub := "disable"
		if on {
			sub = "enable"
		}
		if err := m.runOK(sub, LaunchdServiceTarget(m.uid, label)); err != nil {
			if on {
				return i18n.Errorf("failed to enable autostart of %s: %w", label, err)
			}
			return i18n.Errorf("failed to disable autostart of %s: %w", label, err)
		}
	}
	return nil
}

func LaunchdLabelDisabled(run func(timeout time.Duration, name string, args ...string) (code int, output string, err error), uid int, label string) (bool, error) {
	code, out, err := run(CallTimeout, "launchctl", "print-disabled", fmt.Sprintf("gui/%d", uid))
	if err != nil {
		return false, err
	}
	if code != 0 {
		return false, i18n.Errorf("launchctl print-disabled exit code %d: %s", code, strings.TrimSpace(out))
	}
	for _, line := range strings.Split(out, "\n") {
		eq := strings.Index(line, "=>")
		if eq < 0 {
			continue
		}
		name := strings.Trim(strings.TrimSpace(line[:eq]), `"`)
		if name != label {
			continue
		}
		switch strings.TrimSpace(line[eq+len("=>"):]) {
		case "true", "disabled":
			return true, nil
		case "false", "enabled":
			return false, nil
		}

	}
	return false, nil
}

func (m *launchdManager) Start() error {
	target := LaunchdServiceTarget(m.uid, m.label)
	if err := m.runOK("enable", target); err != nil {
		return i18n.Errorf("failed to enable service: %w", err)
	}
	code, _, err := m.launchctl("print", target)
	if err != nil {
		return err
	}
	if code == 0 {
		if err := m.runOK("kickstart", "-k", target); err != nil {
			return i18n.Errorf("failed to start service: %w", err)
		}
		return nil
	}
	if err := m.runOK("bootstrap", fmt.Sprintf("gui/%d", m.uid), m.plistPath); err != nil {
		return i18n.Errorf("failed to load service: %w", err)
	}
	return nil
}

func (m *launchdManager) Stop() error {
	if err := BootoutIgnoringMissing(m.run, m.uid, m.label); err != nil {
		return i18n.Errorf("failed to remove service: %w", err)
	}
	if err := m.runOK("disable", LaunchdServiceTarget(m.uid, m.label)); err != nil {
		return i18n.Errorf("failed to disable autostart: %w", err)
	}
	return nil
}

func (m *launchdManager) Restart() error {
	if err := m.Stop(); err != nil {
		return i18n.Errorf("restart: stop failed: %w", err)
	}
	if err := m.Start(); err != nil {
		return i18n.Errorf("restart: start failed: %w", err)
	}
	return nil
}

var bootoutSettleInterval = 100 * time.Millisecond

var bootoutSettleTimeout = 5 * time.Second

func WaitBootoutComplete(run func(timeout time.Duration, name string, args ...string) (code int, output string, err error), uid int, label string, timeout time.Duration) error {
	deadline := time.Now().Add(timeout)
	target := LaunchdServiceTarget(uid, label)
	for {
		code, _, err := run(CallTimeout, "launchctl", "print", target)
		if err != nil {
			return err
		}
		if code != 0 {
			return nil
		}
		if time.Now().Add(bootoutSettleInterval).After(deadline) {
			return i18n.Errorf("launchctl bootout returned, but service %s was still loaded after %v (print still exits 0)", label, timeout)
		}
		time.Sleep(bootoutSettleInterval)
	}
}

func BootoutIgnoringMissing(run func(timeout time.Duration, name string, args ...string) (code int, output string, err error), uid int, label string) error {
	target := LaunchdServiceTarget(uid, label)
	code, out, err := run(CallTimeout, "launchctl", "print", target)
	if err != nil {
		return err
	}
	if code != 0 {
		return nil
	}
	code, out, err = run(CallTimeout, "launchctl", "bootout", target)
	if err != nil {
		return err
	}
	if code != 0 {
		return i18n.Errorf("launchctl bootout exit code %d: %s", code, strings.TrimSpace(out))
	}
	return WaitBootoutComplete(run, uid, label, bootoutSettleTimeout)
}
