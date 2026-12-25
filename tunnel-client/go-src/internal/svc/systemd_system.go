//go:build linux

package svc

import (
	"os"

	"github.com/billgone/kailash/tunnel-client/internal/config"
)

type systemdSystemManager struct {
	systemdCore
}

func newSystemdSystem(l config.Layout) *systemdSystemManager {
	return &systemdSystemManager{systemdCore{run: RunCommand}}
}

var geteuid = os.Geteuid

func (m *systemdSystemManager) CanControl() (bool, error) {
	return geteuid() == 0, nil
}

var _ Manager = (*systemdSystemManager)(nil)
