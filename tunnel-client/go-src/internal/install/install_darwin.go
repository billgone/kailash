//go:build darwin

package install

import (
	_ "embed"
	"errors"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"syscall"

	"github.com/billgone/kailash/tunnel-client/internal/config"
	"github.com/billgone/kailash/tunnel-client/internal/runstate"
	"github.com/billgone/kailash/tunnel-client/internal/svc"
)

var plistAsset string

var uiPlistAsset string

func InstallMacOSUser(l config.Layout, opt Options) error {
	const op = "install"
	const total = 8

	if opt.Linger {
		return errors.New("--linger is a Linux user-level install option; macOS has no linger mechanism")
	}

	if _, err := os.Stat(l.BinDir); err != nil {
		return fmt.Errorf("%s not found (%v) — drag Kailash Tunnel Client.app into ~/Applications first, then run install",
			filepath.Dir(l.BinDir), err)
	}
	stepTrace(op, 1, total, "check app bundle", "done")

	uid := os.Getuid()

	wasLoaded, err := loadedViaPrint(runner, uid, svc.LaunchdLabel)
	if err != nil {
		stepTrace(op, 2, total, "record pre-upgrade state", "failed")
		return err
	}
	wasBgDisabled, err := svc.LaunchdLabelDisabled(runner, uid, svc.LaunchdLabel)
	if err != nil {
		stepTrace(op, 2, total, "record pre-upgrade state", "failed")
		return err
	}
	wasUIDisabled, err := svc.LaunchdLabelDisabled(runner, uid, svc.LaunchdUILabel)
	if err != nil {
		stepTrace(op, 2, total, "record pre-upgrade state", "failed")
		return err
	}
	stepTrace(op, 2, total, "record pre-upgrade state", "done")

	if wasLoaded {
		if err := svc.BootoutIgnoringMissing(runner, uid, svc.LaunchdLabel); err != nil {
			stepTrace(op, 3, total, "stop old background program", "failed")
			return fmt.Errorf("upgrade: failed to stop the old background program: %w", err)
		}
		stepTrace(op, 3, total, "stop old background program", "done")
	} else {
		stepTrace(op, 3, total, "stop old background program", "skipped (not loaded)")
	}

	if err := runStep(op, 4, total, "create log directory", func() error {
		return os.MkdirAll(filepath.Dir(l.LogFile), 0o700)
	}); err != nil {
		return fmt.Errorf("failed to create log directory: %w", err)
	}

	if err := runStep(op, 5, total, "write plists", func() error {
		if err := writeFileText(svc.LaunchAgentsPlistPath(l.Home, svc.LaunchdLabel),
			replacePlaceholders(plistAsset, map[string]string{"@HOME@": xmlEscape(l.Home)}), 0o644); err != nil {
			return fmt.Errorf("failed to write background program plist: %w", err)
		}
		if err := writeFileText(svc.LaunchAgentsPlistPath(l.Home, svc.LaunchdUILabel),
			replacePlaceholders(uiPlistAsset, map[string]string{"@HOME@": xmlEscape(l.Home)}), 0o644); err != nil {
			return fmt.Errorf("failed to write tray plist: %w", err)
		}
		return nil
	}); err != nil {
		return err
	}

	if wasLoaded {
		if err := runStep(op, 6, total, "reload background program", func() error {
			return bootstrapPlist(runner, uid, svc.LaunchAgentsPlistPath(l.Home, svc.LaunchdLabel))
		}); err != nil {
			return fmt.Errorf("upgrade: failed to reload the background program: %w", err)
		}
	} else {
		stepTrace(op, 6, total, "reload background program", "skipped (was not loaded)")
	}

	if wasBgDisabled || wasUIDisabled {
		if err := runStep(op, 7, total, "restore autostart-off records", func() error {
			if wasBgDisabled {
				if err := disableService(runner, uid, svc.LaunchdLabel); err != nil {
					return fmt.Errorf("upgrade: failed to keep the background program autostart off: %w", err)
				}
			}
			if wasUIDisabled {
				if err := disableService(runner, uid, svc.LaunchdUILabel); err != nil {
					return fmt.Errorf("upgrade: failed to keep the tray autostart off: %w", err)
				}
			}
			return nil
		}); err != nil {
			return err
		}
	} else {
		stepTrace(op, 7, total, "restore autostart-off records", "skipped (no disable records)")
	}

	return runStep(op, 8, total, "launch tray", func() error {
		return launchTray(l)
	})
}

func UninstallMacOSUser(l config.Layout, opt Options) error {
	const op = "uninstall"
	const total = 6

	uid := os.Getuid()

	if err := runStep(op, 1, total, "stop background program", func() error {
		return svc.BootoutIgnoringMissing(runner, uid, svc.LaunchdLabel)
	}); err != nil {
		return fmt.Errorf("failed to remove background program: %w", err)
	}

	if err := runStep(op, 2, total, "stop tray", func() error {
		return svc.BootoutIgnoringMissing(runner, uid, svc.LaunchdUILabel)
	}); err != nil {
		return fmt.Errorf("failed to remove tray: %w", err)
	}

	removed1, err := removeIfExists(svc.LaunchAgentsPlistPath(l.Home, svc.LaunchdLabel))
	if err != nil {
		stepTrace(op, 3, total, "remove plists", "failed")
		return err
	}
	removed2, err := removeIfExists(svc.LaunchAgentsPlistPath(l.Home, svc.LaunchdUILabel))
	if err != nil {
		stepTrace(op, 3, total, "remove plists", "failed")
		return err
	}
	if removed1 || removed2 {
		stepTrace(op, 3, total, "remove plists", "done")
	} else {
		stepTrace(op, 3, total, "remove plists", "not found (skipped)")
	}

	if err := runStep(op, 4, total, "clear disable records", func() error {
		if err := enableService(runner, uid, svc.LaunchdLabel); err != nil {
			return fmt.Errorf("failed to clear the background program disable record: %w", err)
		}
		if err := enableService(runner, uid, svc.LaunchdUILabel); err != nil {
			return fmt.Errorf("failed to clear the tray disable record: %w", err)
		}
		return nil
	}); err != nil {
		return err
	}

	if err := runStep(op, 5, total, "remove state files", func() error {
		return runstate.Remove(l.StateDir)
	}); err != nil {
		return fmt.Errorf("failed to remove state files: %w", err)
	}

	if !opt.Purge {
		stepTrace(op, 6, total, "purge config and logs", "skipped (kept)")
		return nil
	}
	return runStep(op, 6, total, "purge config and logs", func() error {
		if err := os.RemoveAll(l.StateDir); err != nil {
			return fmt.Errorf("failed to remove state directory (including config): %w", err)
		}
		if err := os.RemoveAll(filepath.Dir(l.LogFile)); err != nil {
			return fmt.Errorf("failed to remove log directory: %w", err)
		}
		return nil
	})
}

func enableService(run Runner, uid int, label string) error {
	code, out, err := run(svc.CallTimeout, "launchctl", "enable", svc.LaunchdServiceTarget(uid, label))
	if err != nil {
		return err
	}
	if code != 0 {
		return fmt.Errorf("launchctl enable exit code %d: %s", code, strings.TrimSpace(out))
	}
	return nil
}

func disableService(run Runner, uid int, label string) error {
	code, out, err := run(svc.CallTimeout, "launchctl", "disable", svc.LaunchdServiceTarget(uid, label))
	if err != nil {
		return err
	}
	if code != 0 {
		return fmt.Errorf("launchctl disable exit code %d: %s", code, strings.TrimSpace(out))
	}
	return nil
}

func loadedViaPrint(run Runner, uid int, label string) (bool, error) {
	code, _, err := run(svc.CallTimeout, "launchctl", "print", svc.LaunchdServiceTarget(uid, label))
	if err != nil {
		return false, err
	}
	return code == 0, nil
}

func bootstrapPlist(run Runner, uid int, plistPath string) error {
	code, out, err := run(svc.CallTimeout, "launchctl", "bootstrap", fmt.Sprintf("gui/%d", uid), plistPath)
	if err != nil {
		return err
	}
	if code != 0 {
		return fmt.Errorf("launchctl bootstrap exit code %d: %s", code, strings.TrimSpace(out))
	}
	return nil
}

func launchTray(l config.Layout) error {
	uiPath := filepath.Join(l.BinDir, svc.UIBinName)
	cmd := exec.Command(uiPath)
	cmd.SysProcAttr = &syscall.SysProcAttr{Setsid: true}
	if err := cmd.Start(); err != nil {
		return fmt.Errorf("failed to launch tray: %w", err)
	}
	return nil
}
