//go:build linux

package main

import (
	"errors"
	"fmt"
	"strings"

	"github.com/billgone/kailash/tunnel-client/internal/config"
	"github.com/billgone/kailash/tunnel-client/internal/i18n"
	"github.com/billgone/kailash/tunnel-client/internal/install"
	"github.com/billgone/kailash/tunnel-client/internal/svc"
)

func preControlCheck(l config.Layout) error {
	m, err := svc.New(l)
	if err != nil {
		return fmt.Errorf("get service manager: %w", err)
	}
	can, err := m.CanControl()
	if err != nil {
		return fmt.Errorf("cannot determine whether the current user may perform this operation: %w", err)
	}
	if !can {
		return errors.New("the current user is not allowed to do this operation (system-level installation requires root)")
	}
	return nil
}

func preInstallCheck(l config.Layout) error {
	if !l.System && strings.ContainsAny(l.Home, "\r\n") {
		return fmt.Errorf("the Linux home path contains a carriage return or line feed and cannot be used for a Desktop Entry: %q", l.Home)
	}
	return nil
}

func installUser(l config.Layout, opt install.Options) error {
	if l.System {
		return errors.New("system-level installation is managed by the .deb package; to install a new version use dpkg -i / apt install; the command-line install/uninstall only target user-level installations")
	}
	m, err := svc.New(l)
	if err != nil {
		return fmt.Errorf("get service manager: %w", err)
	}
	return install.InstallLinuxUser(l, opt, m)
}

func uninstallUser(l config.Layout, opt install.Options) error {
	if l.System {
		return errors.New("system-level installation is managed by the .deb package; to uninstall use apt remove / dpkg -r; the command-line install/uninstall only target user-level installations")
	}
	m, err := svc.New(l)
	if err != nil {
		return fmt.Errorf("get service manager: %w", err)
	}
	return install.UninstallLinuxUser(l, opt, m)
}

func prepareUpgradeUser(config.Layout) error {
	return errors.New(i18n.Tr("prepare-upgrade is only for the Windows MSI upgrade script (design §4); Linux has no MSI package — overwrite the program files and run install --user to upgrade"))
}
