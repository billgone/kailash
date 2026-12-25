//go:build windows

package svc

import (
	"encoding/csv"
	"io"
	"strconv"
	"strings"
	"time"
	"unicode/utf16"
	"unsafe"

	"golang.org/x/sys/windows"

	"github.com/billgone/kailash/tunnel-client/internal/config"
	"github.com/billgone/kailash/tunnel-client/internal/i18n"
	"github.com/billgone/kailash/tunnel-client/internal/runstate"
)

const scheduledTaskNamePrefix = "Kailash Tunnel Client-"

func CurrentUserSID() (string, error) {
	tu, err := windows.GetCurrentProcessToken().GetTokenUser()
	if err != nil {
		return "", i18n.Errorf("cannot get user information of the current process token: %w", err)
	}
	var s *uint16
	if err := windows.ConvertSidToStringSid(tu.User.Sid, &s); err != nil {
		return "", i18n.Errorf("failed to convert user SID to string: %w", err)
	}

	defer windows.LocalFree((windows.Handle)(unsafe.Pointer(s)))
	return windows.UTF16ToString((*[256]uint16)(unsafe.Pointer(s))[:]), nil
}

func ScheduledTaskName() (string, error) {
	sid, err := CurrentUserSID()
	if err != nil {
		return "", err
	}
	return scheduledTaskNamePrefix + sid, nil
}

type schedtaskManager struct {
	run cmdRunner

	taskName string

	stateDir      string
	expectedPaths []string

	alive func(pid int, expected ...string) bool

	aliveState func(pid int, expected ...string) ProcessState

	reg RegStore

	uiPath string
}

func newSchedtask(l config.Layout) (*schedtaskManager, error) {
	name, err := ScheduledTaskName()
	if err != nil {
		return nil, err
	}
	return &schedtaskManager{
		run:           RunCommand,
		taskName:      name,
		stateDir:      l.StateDir,
		expectedPaths: []string{l.CLIPath(), l.BackgroundPath()},
		alive:         ProcessAlive,
		aliveState:    ProcessAliveState,
		reg:           WindowsRegStore{},
		uiPath:        UIBinPath(l),
	}, nil
}

var _ Manager = (*schedtaskManager)(nil)

func (m *schedtaskManager) schtasks(args ...string) (int, string, error) {
	return m.run(CallTimeout, "schtasks", args...)
}

func (m *schedtaskManager) runOK(args ...string) error {
	code, out, err := m.schtasks(args...)
	if err != nil {
		return err
	}
	if code != 0 {
		return i18n.Errorf("schtasks %s exit code %d: %s", args[0], code, strings.TrimSpace(out))
	}
	return nil
}

func ScheduledTaskXML(run func(timeout time.Duration, name string, args ...string) (code int, output string, err error), taskName string) (exists bool, xmlText string, err error) {
	code, out, err := run(CallTimeout, "schtasks", "/query", "/tn", taskName, "/xml")
	if err != nil {
		return false, "", err
	}
	if code != 0 {
		exists, probeErr := schtasksTaskExists(run, taskName)
		if probeErr != nil {
			return false, "", i18n.Errorf("schtasks /query /xml exit code %d: %s; checking task existence via the full task list also failed: %w",
				code, strings.TrimSpace(out), probeErr)
		}
		if !exists {
			return false, "", nil
		}

		return false, "", i18n.Errorf("schtasks /query /xml exit code %d: %s", code, strings.TrimSpace(out))
	}
	return true, decodeSchtasksOutput(out), nil
}

func (m *schedtaskManager) queryTaskXML() (exists bool, xmlText string, err error) {
	return ScheduledTaskXML(m.run, m.taskName)
}

func schtasksTaskExists(run func(timeout time.Duration, name string, args ...string) (code int, output string, err error), taskName string) (bool, error) {
	code, out, err := run(CallTimeout, "schtasks", "/query", "/fo", "csv", "/nh")
	if err != nil {
		return false, err
	}
	if code != 0 {
		return false, i18n.Errorf("schtasks /query list exit code %d: %s", code, strings.TrimSpace(out))
	}
	return csvTaskListContains(out, taskName)
}

func csvTaskListContains(listOutput, taskName string) (bool, error) {
	rec := csv.NewReader(strings.NewReader(listOutput))
	rec.FieldsPerRecord = -1
	for {
		row, err := rec.Read()
		if err == io.EOF {
			return false, nil
		}
		if err != nil {
			return false, i18n.Errorf("failed to parse the task list output: %w", err)
		}
		if len(row) < 1 {
			continue
		}
		if strings.EqualFold(strings.TrimPrefix(row[0], `\`), taskName) {
			return true, nil
		}
	}
}

func decodeSchtasksOutput(out string) string {
	b := []byte(out)
	switch {
	case len(b) >= 2 && b[0] == 0xFF && b[1] == 0xFE:
		return utf16Decode(b[2:], false)
	case len(b) >= 2 && b[0] == 0xFE && b[1] == 0xFF:
		return utf16Decode(b[2:], true)
	}
	return out
}

func utf16Decode(b []byte, bigEndian bool) string {
	if len(b)%2 == 1 {
		b = b[:len(b)-1]
	}
	units := make([]uint16, len(b)/2)
	for i := range units {
		if bigEndian {
			units[i] = uint16(b[2*i])<<8 | uint16(b[2*i+1])
		} else {
			units[i] = uint16(b[2*i]) | uint16(b[2*i+1])<<8
		}
	}
	return string(utf16.Decode(units))
}

func taskEnabledFromXML(xmlText string) bool {
	return !strings.Contains(xmlText, "<Enabled>false</Enabled>")
}

func (m *schedtaskManager) Running() (bool, error) {
	exists, xmlText, err := m.queryTaskXML()
	if err != nil {
		return false, err
	}
	if !exists {
		return false, i18n.Errorf("%w: %s (not installed yet?)", ErrUnitMissing, m.taskName)
	}
	if !taskEnabledFromXML(xmlText) {
		return false, nil
	}
	pid, err := runstate.ReadPID(m.stateDir)
	if err != nil {
		return false, nil
	}
	return m.alive(pid, m.expectedPaths...), nil
}

func (m *schedtaskManager) Enabled() (bool, error) {
	exists, xmlText, err := m.queryTaskXML()
	if err != nil {
		return false, err
	}
	if !exists {
		return false, nil
	}
	if !taskEnabledFromXML(xmlText) {
		return false, nil
	}
	_, _, runExists, err := m.reg.GetString(WindowsRunKeyPath, UIBinName)
	if err != nil {
		return false, err
	}
	return runExists, nil
}

func (m *schedtaskManager) SetAutostart(on bool) error {
	exists, _, err := m.queryTaskXML()
	if err != nil {
		return i18n.Errorf("cannot verify whether the scheduled task exists: %w", err)
	}
	if !exists {
		return i18n.Errorf("cannot change autostart: the scheduled task does not exist (not installed?)")
	}
	if on {
		if err := m.runOK("/change", "/tn", m.taskName, "/enable"); err != nil {
			return i18n.Errorf("failed to enable the scheduled task: %w", err)
		}

		if err := m.reg.SetString(WindowsRunKeyPath, UIBinName, m.uiPath, false); err != nil {
			return i18n.Errorf("failed to write the tray autostart registry value: %w", err)
		}
		return nil
	}
	if err := m.runOK("/change", "/tn", m.taskName, "/disable"); err != nil {
		return i18n.Errorf("failed to disable the scheduled task: %w", err)
	}
	if err := m.reg.DeleteValue(WindowsRunKeyPath, UIBinName); err != nil {
		return i18n.Errorf("failed to remove the tray autostart registry value: %w", err)
	}
	return nil
}

func (m *schedtaskManager) Start() error {
	if err := m.runOK("/change", "/tn", m.taskName, "/enable"); err != nil {
		return i18n.Errorf("failed to enable the scheduled task: %w", err)
	}
	if err := m.runOK("/run", "/tn", m.taskName); err != nil {
		return i18n.Errorf("failed to start the scheduled task: %w", err)
	}
	return nil
}

func (m *schedtaskManager) Stop() error {
	exists, _, err := m.queryTaskXML()
	if err != nil {
		return i18n.Errorf("cannot verify whether the scheduled task exists: %w", err)
	}
	if exists {
		if err := m.runOK("/change", "/tn", m.taskName, "/disable"); err != nil {
			return i18n.Errorf("failed to disable the scheduled task: %w", err)
		}
	}

	pid, err := runstate.ReadPID(m.stateDir)
	if err != nil {
		return nil
	}
	if !m.alive(pid, m.expectedPaths...) {
		return nil
	}
	return KillTree(m.run, pid, m.expectedPaths, m.aliveState)
}

func KillTree(run func(timeout time.Duration, name string, args ...string) (code int, output string, err error), pid int, expectedExecutables []string, aliveState func(pid int, expected ...string) ProcessState) error {
	code, out, err := run(CallTimeout, "taskkill", "/F", "/T", "/PID", strconv.Itoa(pid))
	if err != nil {
		return err
	}
	if code == 0 {
		return nil
	}
	if aliveState(pid, expectedExecutables...) == ProcessGone {
		return nil
	}
	return i18n.Errorf("failed to kill the process tree (taskkill exit code %d): %s", code, strings.TrimSpace(out))
}

func (m *schedtaskManager) Restart() error {
	if err := m.Stop(); err != nil {
		return i18n.Errorf("restart: stop failed: %w", err)
	}
	if err := m.Start(); err != nil {
		return i18n.Errorf("restart: start failed: %w", err)
	}
	return nil
}

func (m *schedtaskManager) CanControl() (bool, error) {
	return true, nil
}
