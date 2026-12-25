//go:build linux

package svc

import (
	_ "embed"
	"os"
	"path/filepath"
	"strings"

	"github.com/billgone/kailash/tunnel-client/internal/config"
	"github.com/billgone/kailash/tunnel-client/internal/i18n"
)

var uiAutostartAsset string

func UIAutostartPath(home string) string {
	return filepath.Join(home, ".config", "autostart", "kailash-tunnel-client-ui.desktop")
}

func DesktopExecArg(path string) string {
	path = strings.ReplaceAll(path, "%", "%%")
	stringEscaped := strings.ReplaceAll(path, `\`, `\\`)
	execEscaped := strings.ReplaceAll(stringEscaped, `\`, `\\`)
	execEscaped = strings.NewReplacer(
		`"`, `\\"`,
		`$`, `\\$`,
		"`", "\\\\`",
	).Replace(execEscaped)
	return `"` + execEscaped + `"`
}

func renderUIAutostartEntry(l config.Layout) string {
	uiDesktopPath := filepath.Join(l.Home, ".local", "share", "kailash-tunnel-client", UIBinName)
	execReplacement := "/bin/sh -c " + DesktopExecArg(`exec "$0" "$@"`) + " " + DesktopExecArg(uiDesktopPath)
	return strings.NewReplacer(
		"@HOME@/.local/share/kailash-tunnel-client/"+UIBinName, execReplacement,
	).Replace(uiAutostartAsset)
}

func WriteUIAutostartEntry(l config.Layout) error {
	return writeFileText(UIAutostartPath(l.Home), renderUIAutostartEntry(l), 0o644)
}

func RemoveUIAutostartEntry(l config.Layout) error {
	if err := os.Remove(UIAutostartPath(l.Home)); err != nil && !os.IsNotExist(err) {
		return i18n.Errorf("failed to remove autostart entry %s: %w", UIAutostartPath(l.Home), err)
	}
	return nil
}

func uiAutostartEntryExists(home string) (bool, error) {
	_, err := os.Stat(UIAutostartPath(home))
	switch {
	case err == nil:
		return true, nil
	case os.IsNotExist(err):
		return false, nil
	default:
		return false, i18n.Errorf("cannot verify whether autostart entry %s exists: %w", UIAutostartPath(home), err)
	}
}

func writeFileText(path, content string, perm os.FileMode) error {
	dir := filepath.Dir(path)
	if err := os.MkdirAll(dir, 0o755); err != nil {
		return i18n.Errorf("failed to create directory %s: %w", dir, err)
	}
	tmp, err := os.CreateTemp(dir, filepath.Base(path)+".tmp-*")
	if err != nil {
		return err
	}
	if _, err := tmp.WriteString(content); err != nil {
		tmp.Close()
		os.Remove(tmp.Name())
		return err
	}
	if err := tmp.Chmod(perm); err != nil {
		tmp.Close()
		os.Remove(tmp.Name())
		return err
	}
	if err := tmp.Close(); err != nil {
		os.Remove(tmp.Name())
		return err
	}
	if err := os.Rename(tmp.Name(), path); err != nil {
		os.Remove(tmp.Name())
		return err
	}
	return nil
}
