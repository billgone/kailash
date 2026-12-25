//go:build linux

package svc

import (
	"github.com/billgone/kailash/tunnel-client/internal/config"
)

type systemdUserManager struct {
	systemdCore
	l config.Layout
}

func newSystemdUser(l config.Layout) *systemdUserManager {
	return &systemdUserManager{systemdCore{run: RunCommand, scope: []string{"--user"}}, l}
}

func (m *systemdUserManager) CanControl() (bool, error) {
	return true, nil
}

func (m *systemdUserManager) Enabled() (bool, error) {
	unitEnabled, err := m.systemdCore.Enabled()
	if err != nil || !unitEnabled {
		return false, err
	}
	return uiAutostartEntryExists(m.l.Home)
}

func (m *systemdUserManager) SetAutostart(on bool) error {
	if err := m.systemdCore.SetAutostart(on); err != nil {
		return err
	}
	if on {
		return WriteUIAutostartEntry(m.l)
	}
	return RemoveUIAutostartEntry(m.l)
}

var _ Manager = (*systemdUserManager)(nil)
