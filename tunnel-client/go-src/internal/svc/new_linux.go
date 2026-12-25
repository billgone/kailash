//go:build linux

package svc

import (
	"github.com/billgone/kailash/tunnel-client/internal/config"
)

func newPlatformManager(l config.Layout) (Manager, error) {
	if l.System {
		return newSystemdSystem(l), nil
	}
	return newSystemdUser(l), nil
}
