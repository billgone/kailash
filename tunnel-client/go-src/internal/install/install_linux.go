//go:build linux

package install

import (
	_ "embed"
	"errors"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"strconv"
	"strings"
	"syscall"

	"github.com/billgone/kailash/tunnel-client/internal/config"
	"github.com/billgone/kailash/tunnel-client/internal/runstate"
	"github.com/billgone/kailash/tunnel-client/internal/svc"
)

var unitAsset string

var desktopAsset string

var sourceDir = func() (string, error) {
	self, err := os.Executable()
	if err != nil {
		return "", fmt.Errorf("failed to locate install source (own executable): %w", err)
	}
	return filepath.Dir(self), nil
}

func programFiles(l config.Layout, srcDir string) [][2]string {
	return [][2]string{
		{filepath.Join(srcDir, config.CLIBinName), filepath.Join(l.BinDir, config.CLIBinName)},
		{filepath.Join(srcDir, svc.UIBinName), filepath.Join(filepath.Dir(l.ChiselPath), svc.UIBinName)},
		{filepath.Join(srcDir, filepath.Base(l.ChiselPath)), l.ChiselPath},
	}
}

func checkSourceFiles(l config.Layout, srcDir string) error {
	for _, pair := range programFiles(l, srcDir) {
		if _, err := os.Stat(pair[0]); err != nil {
			return fmt.Errorf("missing program file %s in install source (%v) — incomplete package? the three files must sit in the same directory", pair[0], err)
		}
	}
	return nil
}

func InstallLinuxUser(l config.Layout, opt Options, m svc.Manager) error {
	const op = "install"
	const total = 11

	if strings.ContainsAny(l.Home, "\r\n") {
		return fmt.Errorf("Linux home path contains a carriage return or line feed and cannot be written into a Desktop Entry: %q", l.Home)
	}

	if _, err := os.Stat(config.SystemUnitPath); err == nil {
		return fmt.Errorf("a system-level instance is already installed (unit file %s exists): system-level and user-level installs cannot coexist, uninstall one before installing the other",
			config.SystemUnitPath)
	}
	stepTrace(op, 1, total, "check system-level coexistence", "done")

	srcDir, err := sourceDir()
	if err != nil {
		stepTrace(op, 2, total, "check install source", "failed")
		return err
	}
	if err := runStep(op, 2, total, "check install source", func() error {
		return checkSourceFiles(l, srcDir)
	}); err != nil {
		return err
	}

	wasRunning, wasEnabled, fresh, err := recordState(m)
	if err != nil {
		stepTrace(op, 3, total, "record current unit state", "failed")
		return err
	}
	if fresh {
		stepTrace(op, 3, total, "record current unit state", "done (fresh install)")
	} else {
		stepTrace(op, 3, total, "record current unit state", "done")
	}

	if wasRunning {
		if err := runStep(op, 4, total, "stop old program", func() error {
			return systemctl("stop", svc.UnitName)
		}); err != nil {
			return fmt.Errorf("upgrade: failed to stop the old program: %w", err)
		}
	} else {
		stepTrace(op, 4, total, "stop old program", "skipped (not running)")
	}

	if err := runStep(op, 5, total, "copy program files", func() error {
		for _, pair := range programFiles(l, srcDir) {
			if err := copyFileBinary(pair[0], pair[1]); err != nil {
				return err
			}
		}
		if err := os.MkdirAll(l.StateDir, 0o700); err != nil {
			return fmt.Errorf("failed to create state directory: %w", err)
		}
		return nil
	}); err != nil {
		return err
	}

	unitPath := filepath.Join(l.Home, ".config", "systemd", "user", svc.UnitName)
	if err := runStep(op, 6, total, "write unit file", func() error {
		return writeFileText(unitPath, unitAsset, 0o644)
	}); err != nil {
		return fmt.Errorf("failed to write unit file: %w", err)
	}

	uiDesktopPath := filepath.Join(l.Home, ".local", "share", "kailash-tunnel-client", svc.UIBinName)
	execReplacement := map[string]string{
		"@HOME@/.local/share/kailash-tunnel-client/" + svc.UIBinName: "/bin/sh -c " + svc.DesktopExecArg(`exec "$0" "$@"`) + " " + svc.DesktopExecArg(uiDesktopPath),
	}
	if err := runStep(op, 7, total, "write desktop entries", func() error {
		if err := writeFileText(filepath.Join(l.Home, ".local", "share", "applications", "kailash-tunnel-client.desktop"),
			replacePlaceholders(desktopAsset, execReplacement), 0o644); err != nil {
			return fmt.Errorf("failed to write application menu entry: %w", err)
		}
		if fresh || wasEnabled {
			if err := svc.WriteUIAutostartEntry(l); err != nil {
				return fmt.Errorf("failed to write tray autostart entry: %w", err)
			}
		}
		return nil
	}); err != nil {
		return err
	}

	if err := runStep(op, 8, total, "systemd daemon-reload", func() error {
		return systemctl("daemon-reload")
	}); err != nil {
		return fmt.Errorf("daemon-reload failed: %w", err)
	}

	restored := false
	if fresh || wasEnabled {
		if err := systemctl("enable", svc.UnitName); err != nil {
			stepTrace(op, 9, total, "restore unit state", "failed")
			return fmt.Errorf("failed to enable unit: %w", err)
		}
		restored = true
	}
	if wasRunning {
		if err := systemctl("start", svc.UnitName); err != nil {
			stepTrace(op, 9, total, "restore unit state", "failed")
			return fmt.Errorf("upgrade: failed to restart: %w", err)
		}
		restored = true
	}
	if !fresh && !wasEnabled {
		if err := systemctl("disable", svc.UnitName); err != nil {
			stepTrace(op, 9, total, "restore unit state", "failed")
			return fmt.Errorf("upgrade: failed to keep autostart off: %w", err)
		}
		restored = true
	}
	if restored {
		stepTrace(op, 9, total, "restore unit state", "done")
	} else {
		stepTrace(op, 9, total, "restore unit state", "skipped (was disabled)")
	}

	if !opt.Linger {
		stepTrace(op, 10, total, "enable linger", "skipped (not requested)")
	} else if err := runStep(op, 10, total, "enable linger", enableLinger); err != nil {
		return err
	}

	launched, err := launchTrayIfDesktop(l)
	if err != nil {
		stepTrace(op, 11, total, "launch tray", "failed")
		return err
	}
	if launched {
		stepTrace(op, 11, total, "launch tray", "done")
	} else {
		stepTrace(op, 11, total, "launch tray", "skipped (no desktop session)")
	}
	return nil
}

func UninstallLinuxUser(l config.Layout, opt Options, m svc.Manager) error {
	const op = "uninstall"
	const total = 7

	if err := runStep(op, 1, total, "stop and disable unit", func() error {
		return m.Stop()
	}); err != nil {
		return fmt.Errorf("failed to stop unit: %w", err)
	}

	removed, err := removeIfExists(filepath.Join(l.Home, ".config", "systemd", "user", svc.UnitName))
	if err != nil {
		stepTrace(op, 2, total, "remove unit file", "failed")
		return err
	}
	if removed {
		stepTrace(op, 2, total, "remove unit file", "done")
	} else {
		stepTrace(op, 2, total, "remove unit file", "not found (skipped)")
	}
	if err := runStep(op, 3, total, "systemd daemon-reload", func() error {
		return systemctl("daemon-reload")
	}); err != nil {
		return fmt.Errorf("daemon-reload failed: %w", err)
	}

	removed1, err := removeIfExists(filepath.Join(l.Home, ".local", "share", "applications", "kailash-tunnel-client.desktop"))
	if err != nil {
		stepTrace(op, 4, total, "remove desktop entries", "failed")
		return err
	}
	removed2, err := removeIfExists(filepath.Join(l.Home, ".config", "autostart", "kailash-tunnel-client-ui.desktop"))
	if err != nil {
		stepTrace(op, 4, total, "remove desktop entries", "failed")
		return err
	}
	if removed1 || removed2 {
		stepTrace(op, 4, total, "remove desktop entries", "done")
	} else {
		stepTrace(op, 4, total, "remove desktop entries", "not found (skipped)")
	}

	shareDir := filepath.Dir(l.ChiselPath)
	removedAny := false
	for _, path := range []string{
		filepath.Join(l.BinDir, config.CLIBinName),
		filepath.Join(shareDir, svc.UIBinName),
		l.ChiselPath,
	} {
		removed, err := removeIfExists(path)
		if err != nil {
			stepTrace(op, 5, total, "remove program files", "failed")
			return err
		}
		removedAny = removedAny || removed
	}
	if err := os.Remove(shareDir); err != nil && !os.IsNotExist(err) {
		stepTrace(op, 5, total, "remove program files", "failed")
		return fmt.Errorf("failed to remove share directory %s (not empty?): %w", shareDir, err)
	}
	if removedAny {
		stepTrace(op, 5, total, "remove program files", "done")
	} else {
		stepTrace(op, 5, total, "remove program files", "not found (skipped)")
	}

	if err := runStep(op, 6, total, "remove state files", func() error {
		return runstate.Remove(l.StateDir)
	}); err != nil {
		return fmt.Errorf("failed to remove state files: %w", err)
	}

	if !opt.Purge {
		stepTrace(op, 7, total, "purge config and logs", "skipped (kept)")
		return nil
	}
	return runStep(op, 7, total, "purge config and logs", func() error {
		if err := os.RemoveAll(l.StateDir); err != nil {
			return fmt.Errorf("failed to remove state directory (including logs): %w", err)
		}
		if err := os.RemoveAll(filepath.Dir(l.ConfigFile)); err != nil {
			return fmt.Errorf("failed to remove config directory: %w", err)
		}
		return nil
	})
}

func recordState(m svc.Manager) (wasRunning, wasEnabled, fresh bool, err error) {
	wasRunning, err = m.Running()
	switch {
	case err == nil:
	case errors.Is(err, svc.ErrUnitMissing):
		return false, false, true, nil
	default:
		return false, false, false, fmt.Errorf("cannot determine current unit state: %w", err)
	}
	wasEnabled, err = m.Enabled()
	if err != nil {
		return false, false, false, fmt.Errorf("cannot determine whether the unit is enabled: %w", err)
	}
	return wasRunning, wasEnabled, fresh, nil
}

func systemctl(sub string, args ...string) error {
	code, out, err := runner(svc.CallTimeout, "systemctl", append([]string{"--user", sub}, args...)...)
	if err != nil {
		return err
	}
	if code != 0 {
		return fmt.Errorf("systemctl --user %s failed (exit code %d): %s", sub, code, strings.TrimSpace(out))
	}
	return nil
}

func enableLinger() error {
	code, out, err := runner(svc.CallTimeout, "loginctl", "enable-linger")
	if err != nil {
		return fmt.Errorf("failed to enable linger: %w", err)
	}
	if code != 0 {
		return fmt.Errorf("failed to enable linger (exit code %d): %s", code, strings.TrimSpace(out))
	}
	code, out, err = runner(svc.CallTimeout, "loginctl", "show-user", strconv.Itoa(os.Getuid()), "--property=Linger")
	if err != nil {
		return fmt.Errorf("failed to verify linger result: %w", err)
	}
	if code != 0 || !strings.Contains(out, "Linger=yes") {
		return fmt.Errorf("linger was not enabled (show-user output %q) — some distributions require an administrator to allow user-level linger first",
			strings.TrimSpace(out))
	}
	return nil
}

func launchTrayIfDesktop(l config.Layout) (launched bool, err error) {
	if os.Getenv("DISPLAY") == "" && os.Getenv("WAYLAND_DISPLAY") == "" {
		return false, nil
	}
	uiPath := filepath.Join(filepath.Dir(l.ChiselPath), svc.UIBinName)
	cmd := exec.Command(uiPath)
	cmd.SysProcAttr = &syscall.SysProcAttr{Setsid: true}
	if err := cmd.Start(); err != nil {
		return false, fmt.Errorf("failed to launch tray: %w", err)
	}
	return true, nil
}
