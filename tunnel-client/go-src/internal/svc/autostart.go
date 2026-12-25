package svc

import (
	"github.com/billgone/kailash/tunnel-client/internal/config"
)

func Autostart(l config.Layout, m Manager, on bool) error {
	if err := requireControl(m); err != nil {
		return err
	}
	release, err := Acquire(l.LockFile, ControlLockWait)
	if err != nil {
		return err
	}
	defer release()
	return m.SetAutostart(on)
}
