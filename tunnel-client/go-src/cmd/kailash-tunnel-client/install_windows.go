//go:build windows

package main

import (
	"errors"

	"github.com/billgone/kailash/tunnel-client/internal/config"
	"github.com/billgone/kailash/tunnel-client/internal/install"
)

func preControlCheck(l config.Layout) error { return nil }

func preInstallCheck(config.Layout) error { return nil }

func installUser(l config.Layout, opt install.Options) error {
	if opt.Linger {
		return errors.New("--linger can only be used with a Linux user-level installation (Windows has no linger mechanism)")
	}
	return install.InstallWindowsUser(l, opt)
}

func uninstallUser(l config.Layout, opt install.Options) error {
	return install.UninstallWindowsUser(l, opt)
}

func prepareUpgradeUser(l config.Layout) error {
	return install.PrepareUpgradeWindowsUser(l)
}
