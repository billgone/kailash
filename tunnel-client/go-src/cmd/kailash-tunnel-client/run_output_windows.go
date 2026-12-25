//go:build windows

package main

import (
	"os"
	"path/filepath"

	"golang.org/x/sys/windows"

	"github.com/billgone/kailash/tunnel-client/internal/config"
	"github.com/billgone/kailash/tunnel-client/internal/i18n"
	"github.com/billgone/kailash/tunnel-client/internal/procattr"
)

var runNeedsDiagnosticLog = procattr.WithoutConsole

func redirectRunOutput(l config.Layout) error {
	if !runNeedsDiagnosticLog() {
		return nil
	}
	if err := os.MkdirAll(l.StateDir, 0o700); err != nil {
		return i18n.Errorf("create state directory %s: %w", l.StateDir, err)
	}
	if err := os.MkdirAll(filepath.Dir(l.LogFile), 0o700); err != nil {
		return i18n.Errorf("create log directory %s: %w", filepath.Dir(l.LogFile), err)
	}
	f, err := openDiagnosticLog(l.LogFile)
	if err != nil {
		return i18n.Errorf("open startup diagnostic log %s: %w", l.LogFile, err)
	}
	os.Stdout, os.Stderr = f, f
	return nil
}

func openDiagnosticLog(path string) (*os.File, error) {
	pathUTF16, err := windows.UTF16PtrFromString(path)
	if err != nil {
		return nil, err
	}
	h, err := windows.CreateFile(pathUTF16, windows.FILE_APPEND_DATA,
		windows.FILE_SHARE_READ|windows.FILE_SHARE_WRITE|windows.FILE_SHARE_DELETE,
		nil, windows.OPEN_ALWAYS, windows.FILE_ATTRIBUTE_NORMAL, 0)
	if err != nil {
		return nil, err
	}
	f := os.NewFile(uintptr(h), path)
	if f == nil {
		_ = windows.CloseHandle(h)
		return nil, i18n.Errorf("os.NewFile returned nil")
	}
	return f, nil
}

func usePreparedRunOutput(f *os.File) {
	if runNeedsDiagnosticLog() {
		os.Stdout, os.Stderr = f, f
	}
}
