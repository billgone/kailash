//go:build darwin

package main

import (
	"errors"

	"github.com/billgone/kailash/tunnel-client/internal/config"
	"github.com/billgone/kailash/tunnel-client/internal/i18n"
	"github.com/billgone/kailash/tunnel-client/internal/install"
)

func preControlCheck(l config.Layout) error { return nil }

func preInstallCheck(config.Layout) error { return nil }

func installUser(l config.Layout, opt install.Options) error {
	if opt.Linger {
		return errors.New("--linger can only be used with a Linux user-level installation (macOS has no linger mechanism)")
	}
	return install.InstallMacOSUser(l, opt)
}

func uninstallUser(l config.Layout, opt install.Options) error {
	return install.UninstallMacOSUser(l, opt)
}

func prepareUpgradeUser(config.Layout) error {
	return errors.New(i18n.Tr("prepare-upgrade is only for the Windows MSI upgrade script (design §4); macOS has no MSI package — drag the new Kailash Tunnel Client.app into ~/Applications and run install --user to upgrade"))
}
