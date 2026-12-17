//go:build darwin

package svc

import (
	"github.com/qiangyt/kailash/tunnel-client/internal/config"
)

func newPlatformManager(l config.Layout) (Manager, error) {
	return newLaunchd(l), nil
}
