//go:build windows

package svc

import (
	"errors"
	"fmt"
	"path/filepath"

	"golang.org/x/sys/windows/registry"

	"github.com/billgone/kailash/tunnel-client/internal/config"
)

const WindowsRunKeyPath = `Software\Microsoft\Windows\CurrentVersion\Run`

const TrayImageName = UIBinName + ".exe"

func UIBinPath(l config.Layout) string {
	return filepath.Join(l.BinDir, TrayImageName)
}

type RegStore interface {
	GetString(keyPath, valueName string) (data string, expand bool, exists bool, err error)

	SetString(keyPath, valueName, data string, expand bool) error

	DeleteValue(keyPath, valueName string) error
}

type WindowsRegStore struct{}

func (WindowsRegStore) GetString(keyPath, valueName string) (string, bool, bool, error) {
	k, err := registry.OpenKey(registry.CURRENT_USER, keyPath, registry.QUERY_VALUE)
	if err != nil {
		if errors.Is(err, registry.ErrNotExist) {
			return "", false, false, nil
		}
		return "", false, false, fmt.Errorf("failed to open registry key HKCU\\%s: %w", keyPath, err)
	}

	defer k.Close()
	data, typ, err := k.GetStringValue(valueName)
	if err != nil {
		if errors.Is(err, registry.ErrNotExist) {
			return "", false, false, nil
		}

		return "", false, false, fmt.Errorf("failed to read registry value HKCU\\%s\\%s: %w", keyPath, valueName, err)
	}
	return data, typ == registry.EXPAND_SZ, true, nil
}

func (WindowsRegStore) SetString(keyPath, valueName, data string, expand bool) error {
	k, _, err := registry.CreateKey(registry.CURRENT_USER, keyPath, registry.SET_VALUE)
	if err != nil {
		return fmt.Errorf("failed to open/create registry key HKCU\\%s: %w", keyPath, err)
	}
	defer k.Close()
	if expand {
		err = k.SetExpandStringValue(valueName, data)
	} else {
		err = k.SetStringValue(valueName, data)
	}
	if err != nil {
		return fmt.Errorf("failed to write registry value HKCU\\%s\\%s: %w", keyPath, valueName, err)
	}
	return nil
}

func (WindowsRegStore) DeleteValue(keyPath, valueName string) error {
	k, err := registry.OpenKey(registry.CURRENT_USER, keyPath, registry.SET_VALUE)
	if err != nil {
		if errors.Is(err, registry.ErrNotExist) {
			return nil
		}
		return fmt.Errorf("failed to open registry key HKCU\\%s: %w", keyPath, err)
	}
	defer k.Close()
	if err := k.DeleteValue(valueName); err != nil && !errors.Is(err, registry.ErrNotExist) {
		return fmt.Errorf("failed to delete registry value HKCU\\%s\\%s: %w", keyPath, valueName, err)
	}
	return nil
}
