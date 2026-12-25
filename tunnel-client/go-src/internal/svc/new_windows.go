//go:build windows

package svc

import (
	"github.com/billgone/kailash/tunnel-client/internal/config"
)

func newPlatformManager(l config.Layout) (Manager, error) {
	return newSchedtask(l)
}
