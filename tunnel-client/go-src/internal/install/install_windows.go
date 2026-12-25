//go:build windows

package install

import (
	_ "embed"
	"errors"
	"fmt"
	"io/fs"
	"os"
	"os/exec"
	"path/filepath"
	"sort"
	"strings"
	"unicode/utf16"
	"unsafe"

	"golang.org/x/sys/windows"

	"github.com/billgone/kailash/tunnel-client/internal/config"
	"github.com/billgone/kailash/tunnel-client/internal/runstate"
	"github.com/billgone/kailash/tunnel-client/internal/svc"
)

var taskAsset string

const (
	envKeyPath    = `Environment`
	pathValueName = `Path`
)

var regStoreImpl svc.RegStore = svc.WindowsRegStore{}

var newSvcManager = svc.New

var processAlive = svc.ProcessAlive

var processState = svc.ProcessAliveState

var launchTray = func(l config.Layout) error {
	if err := exec.Command(svc.UIBinPath(l)).Start(); err != nil {
		return fmt.Errorf("failed to launch tray: %w", err)
	}
	return nil
}

func InstallWindowsUser(l config.Layout, opt Options) error {
	const op = "install"
	const total = 9

	if opt.Linger {
		return errors.New("--linger is a Linux user-level install option; Windows has no linger mechanism")
	}

	sid, err := svc.CurrentUserSID()
	if err != nil {
		return err
	}
	taskName, err := svc.ScheduledTaskName()
	if err != nil {
		return err
	}

	autostartManager, err := newSvcManager(l)
	if err != nil {
		return err
	}
	priorAutostartOn, err := autostartManager.Enabled()
	if err != nil {
		return fmt.Errorf("cannot determine the pre-upgrade autostart preference: %w", err)
	}

	if err := runStep(op, 1, total, "kill tray", killTray); err != nil {
		return err
	}

	exists, wasEnabled, wasRunning, err := recordTaskState(l, taskName)
	if err != nil {
		stepTrace(op, 2, total, "record pre-upgrade task state", "failed")
		return err
	}
	if exists {
		if err := runStep(op, 2, total, "record pre-upgrade task state", func() error {
			return schtasksOK("/change", "/tn", taskName, "/disable")
		}); err != nil {
			return fmt.Errorf("upgrade: failed to disable the old task: %w", err)
		}
	} else {
		stepTrace(op, 2, total, "record pre-upgrade task state", "skipped (fresh install)")
	}

	if err := runStep(op, 3, total, "import scheduled task", func() error {
		if err := importTaskXML(l, taskName, sid); err != nil {
			return err
		}
		if exists && !wasEnabled {
			if err := schtasksOK("/change", "/tn", taskName, "/disable"); err != nil {
				return fmt.Errorf("upgrade: failed to restore the user's disabled state: %w", err)
			}
		}
		return nil
	}); err != nil {
		return err
	}

	if err := runStep(op, 4, total, "write tray autostart value", func() error {
		return regStoreImpl.SetString(svc.WindowsRunKeyPath, svc.UIBinName, svc.UIBinPath(l), false)
	}); err != nil {
		return err
	}

	if err := runStep(op, 5, total, "add install directory to user PATH", func() error {
		return ensurePathEntry(l.BinDir)
	}); err != nil {
		return err
	}

	if err := runStep(op, 6, total, "restrict state directory ACL", func() error {
		return restrictStateDirACL(l.StateDir, sid)
	}); err != nil {
		return err
	}

	restored := false
	if wasEnabled {
		if err := schtasksOK("/change", "/tn", taskName, "/enable"); err != nil {
			stepTrace(op, 7, total, "restore task state", "failed")
			return fmt.Errorf("upgrade: failed to restore the enabled state: %w", err)
		}
		restored = true
	}
	if wasRunning {
		if err := schtasksOK("/run", "/tn", taskName); err != nil {
			stepTrace(op, 7, total, "restore task state", "failed")
			return fmt.Errorf("upgrade: failed to restart the background program: %w", err)
		}
		restored = true
	}
	if restored {
		stepTrace(op, 7, total, "restore task state", "done")
	} else {
		stepTrace(op, 7, total, "restore task state", "skipped (task disabled or not installed)")
	}

	if exists && !priorAutostartOn {
		if err := runStep(op, 8, total, "restore autostart preference", func() error {
			return autostartManager.SetAutostart(false)
		}); err != nil {
			return fmt.Errorf("upgrade: failed to keep autostart off: %w", err)
		}
	} else if exists {
		stepTrace(op, 8, total, "restore autostart preference", "skipped (was on)")
	} else {
		stepTrace(op, 8, total, "restore autostart preference", "skipped (fresh install)")
	}

	return runStep(op, 9, total, "launch tray", func() error {
		return launchTray(l)
	})
}

func UninstallWindowsUser(l config.Layout, opt Options) error {
	const op = "uninstall"
	const total = 7

	taskName, err := svc.ScheduledTaskName()
	if err != nil {
		return err
	}

	if err := runStep(op, 1, total, "kill tray", killTray); err != nil {
		return err
	}

	found, err := schtasksIgnoringMissing("/change", taskName, "/tn", taskName, "/disable")
	if err != nil {
		stepTrace(op, 2, total, "disable task and stop background program", "failed")
		return err
	}

	if pid, pidErr := runstate.ReadPID(l.StateDir); pidErr == nil && processAlive(pid, l.CLIPath(), l.BackgroundPath()) {
		if err := svc.KillTree(runner, pid, []string{l.CLIPath(), l.BackgroundPath()}, processState); err != nil {
			stepTrace(op, 2, total, "disable task and stop background program", "failed")
			return err
		}
	}
	if found {
		stepTrace(op, 2, total, "disable task and stop background program", "done")
	} else {
		stepTrace(op, 2, total, "disable task and stop background program", "done (task was missing)")
	}

	found, err = schtasksIgnoringMissing("/delete", taskName, "/tn", taskName, "/f")
	if err != nil {
		stepTrace(op, 3, total, "delete scheduled task", "failed")
		return err
	}
	if found {
		stepTrace(op, 3, total, "delete scheduled task", "done")
	} else {
		stepTrace(op, 3, total, "delete scheduled task", "not found (skipped)")
	}

	if err := runStep(op, 4, total, "remove tray autostart value", func() error {
		return regStoreImpl.DeleteValue(svc.WindowsRunKeyPath, svc.UIBinName)
	}); err != nil {
		return err
	}

	if err := runStep(op, 5, total, "remove install directory from user PATH", func() error {
		return removePathEntry(l.BinDir)
	}); err != nil {
		return err
	}

	if err := runStep(op, 6, total, "remove state files", func() error {
		return runstate.Remove(l.StateDir)
	}); err != nil {
		return fmt.Errorf("failed to remove state files: %w", err)
	}

	if !opt.Purge {
		stepTrace(op, 7, total, "purge state directory", "skipped (kept)")
		return nil
	}
	return runStep(op, 7, total, "purge state directory", func() error {
		return purgeStateDirKeepLock(l.StateDir)
	})
}

func PrepareUpgradeWindowsUser(l config.Layout) error {
	taskName, err := svc.ScheduledTaskName()
	if err != nil {
		return err
	}

	if err := killTray(); err != nil {
		return err
	}

	exists, wasEnabled, _, err := recordTaskState(l, taskName)
	if err != nil {
		return err
	}
	if !exists {
		return nil
	}

	if err := schtasksOK("/change", "/tn", taskName, "/disable"); err != nil {
		return fmt.Errorf("prepare-upgrade: failed to disable the scheduled task: %w", err)
	}

	if pid, pidErr := runstate.ReadPID(l.StateDir); pidErr == nil && processAlive(pid, l.CLIPath(), l.BackgroundPath()) {
		if err := svc.KillTree(runner, pid, []string{l.CLIPath(), l.BackgroundPath()}, processState); err != nil {
			return fmt.Errorf("prepare-upgrade: failed to terminate the background process: %w", err)
		}
	}

	if wasEnabled {
		if err := schtasksOK("/change", "/tn", taskName, "/enable"); err != nil {
			return fmt.Errorf("prepare-upgrade: failed to restore the scheduled task enabled state: %w", err)
		}
	}
	return nil
}

const controlLockFileName = "control.lock"

func purgeStateDirKeepLock(stateDir string) error {
	if _, err := os.Stat(stateDir); os.IsNotExist(err) {
		return nil
	}

	var dirs []string
	err := filepath.WalkDir(stateDir, func(path string, d fs.DirEntry, err error) error {
		if err != nil {
			return err
		}
		if d.IsDir() {
			if path != stateDir {
				dirs = append(dirs, path)
			}
			return nil
		}
		if d.Name() == controlLockFileName {
			return nil
		}
		return os.Remove(path)
	})
	if err != nil {
		return fmt.Errorf("failed to empty state directory %s (control.lock and the directory itself are cleaned up by the CLI after it releases the lock): %w", stateDir, err)
	}
	sort.Slice(dirs, func(i, j int) bool { return len(dirs[i]) > len(dirs[j]) })
	for _, dir := range dirs {
		if err := os.Remove(dir); err != nil {
			return fmt.Errorf("failed to remove subdirectory %s under the state directory: %w", dir, err)
		}
	}
	return nil
}

func recordTaskState(l config.Layout, taskName string) (exists, wasEnabled, wasRunning bool, err error) {
	exists, xmlText, err := svc.ScheduledTaskXML(runner, taskName)
	if err != nil {
		return false, false, false, err
	}
	if !exists {
		return false, false, false, nil
	}
	wasEnabled = taskEnabledFromXML(xmlText)
	if _, pidErr := runstate.ReadPID(l.StateDir); pidErr != nil {
		return true, wasEnabled, false, nil
	}

	return true, wasEnabled, wasEnabled, nil
}

func taskEnabledFromXML(xmlText string) bool {
	return !strings.Contains(xmlText, "<Enabled>false</Enabled>")
}

func importTaskXML(l config.Layout, taskName, sid string) error {
	if err := os.MkdirAll(l.StateDir, 0o700); err != nil {
		return fmt.Errorf("failed to create state directory: %w", err)
	}
	content := replacePlaceholders(taskAsset, map[string]string{
		"@SID@":      sid,
		"@CLI_PATH@": xmlEscape(l.BackgroundPath()),
	})

	content = strings.Replace(content, `encoding="UTF-8"`, `encoding="UTF-16"`, 1)
	tmp, err := os.CreateTemp(l.StateDir, "task-*.xml")
	if err != nil {
		return err
	}
	xmlPath := tmp.Name()

	units := utf16.Encode([]rune(content))
	data := make([]byte, 0, 2+2*len(units))
	data = append(data, 0xFF, 0xFE)
	for _, u := range units {
		data = append(data, byte(u), byte(u>>8))
	}
	if _, err := tmp.Write(data); err != nil {
		tmp.Close()
		os.Remove(xmlPath)
		return err
	}
	if err := tmp.Close(); err != nil {
		os.Remove(xmlPath)
		return err
	}

	if err := schtasksOK("/create", "/tn", taskName, "/xml", xmlPath, "/f"); err != nil {
		if rmErr := os.Remove(xmlPath); rmErr != nil {
			return fmt.Errorf("failed to import the scheduled task (%v); deleting the temporary task.xml %s failed as well (%v), remove it manually", err, xmlPath, rmErr)
		}
		return fmt.Errorf("failed to import the scheduled task: %w", err)
	}
	if err := os.Remove(xmlPath); err != nil {
		return fmt.Errorf("failed to delete the temporary task.xml %s (a file containing the SID and local paths must not stay on disk): %w", xmlPath, err)
	}
	return nil
}

const taskkillNotFoundExitCode = 128

func killTray() error {
	code, out, err := runner(svc.CallTimeout, "taskkill", "/F", "/IM", svc.TrayImageName)
	if err != nil {
		return err
	}
	if code == 0 || code == taskkillNotFoundExitCode {
		return nil
	}
	return fmt.Errorf("failed to terminate the tray (exit code %d): %s", code, strings.TrimSpace(out))
}

func restrictStateDirACL(stateDir, sid string) error {
	code, out, err := runner(svc.CallTimeout, "icacls", stateDir, "/inheritance:r", "/grant:r",
		"*"+sid+":(OI)(CI)F", "*S-1-5-18:(OI)(CI)F", "*S-1-5-32-544:(OI)(CI)F")
	if err != nil {
		return err
	}
	if code != 0 {
		return fmt.Errorf("failed to set the state directory ACL (exit code %d): %s", code, strings.TrimSpace(out))
	}
	return nil
}

var broadcastSettingChange = func() {
	user32 := windows.NewLazySystemDLL("user32.dll")
	sendMessageTimeout := user32.NewProc("SendMessageTimeoutW")
	if err := sendMessageTimeout.Find(); err != nil {
		return
	}
	envPtr, err := windows.UTF16PtrFromString("Environment")
	if err != nil {
		return
	}
	const (
		hwndBroadcast    = 0xFFFF
		wmSettingChange  = 0x001A
		smtoAbortIfHung  = 0x0002
		broadcastTimeout = 1000
	)

	_, _, _ = sendMessageTimeout.Call(
		hwndBroadcast, wmSettingChange, 0,
		uintptr(unsafe.Pointer(envPtr)),
		smtoAbortIfHung, broadcastTimeout)
}

func ensurePathEntry(binDir string) error {
	data, expand, exists, err := regStoreImpl.GetString(envKeyPath, pathValueName)
	if err != nil {
		return err
	}
	if exists && pathContainsDir(data, binDir) {
		return nil
	}

	if err := regStoreImpl.SetString(envKeyPath, pathValueName, appendPathEntry(data, binDir), expand || !exists); err != nil {
		return err
	}
	broadcastSettingChange()
	return nil
}

func removePathEntry(binDir string) error {
	data, expand, exists, err := regStoreImpl.GetString(envKeyPath, pathValueName)
	if err != nil {
		return err
	}
	if !exists {
		return nil
	}
	var kept []string
	changed := false
	for _, e := range strings.Split(data, ";") {
		if strings.EqualFold(e, binDir) {
			changed = true
			continue
		}
		kept = append(kept, e)
	}
	if !changed {
		return nil
	}

	if err := regStoreImpl.SetString(envKeyPath, pathValueName, strings.Join(kept, ";"), expand); err != nil {
		return err
	}

	broadcastSettingChange()
	return nil
}

func pathContainsDir(pathText, dir string) bool {
	for _, e := range strings.Split(pathText, ";") {
		if strings.EqualFold(e, dir) {
			return true
		}
	}
	return false
}

func appendPathEntry(pathText, dir string) string {
	if strings.TrimSpace(pathText) == "" {
		return dir
	}
	return pathText + ";" + dir
}

func schtasksOK(sub string, args ...string) error {
	code, out, err := runner(svc.CallTimeout, "schtasks", append([]string{sub}, args...)...)
	if err != nil {
		return err
	}
	if code != 0 {
		return fmt.Errorf("schtasks %s exit code %d: %s", sub, code, strings.TrimSpace(out))
	}
	return nil
}

func schtasksIgnoringMissing(sub, taskName string, args ...string) (bool, error) {
	code, out, err := runner(svc.CallTimeout, "schtasks", append([]string{sub}, args...)...)
	if err != nil {
		return false, err
	}
	if code == 0 {
		return true, nil
	}
	exists, _, probeErr := svc.ScheduledTaskXML(runner, taskName)
	if probeErr != nil {
		return false, fmt.Errorf("schtasks %s exit code %d: %s; probing whether the task exists failed as well: %v",
			sub, code, strings.TrimSpace(out), probeErr)
	}
	if !exists {
		return false, nil
	}
	return false, fmt.Errorf("schtasks %s exit code %d: %s", sub, code, strings.TrimSpace(out))
}
