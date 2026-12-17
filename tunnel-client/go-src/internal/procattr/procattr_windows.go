//go:build windows

package procattr

import (
	"syscall"

	"golang.org/x/sys/windows"
)

func ProcessAttr() *syscall.SysProcAttr {
	return processAttrForConsole(consoleWindow())
}

var getConsoleWindow = syscall.NewLazyDLL("kernel32.dll").NewProc("GetConsoleWindow")

func consoleWindow() windows.HWND {
	ret, _, _ := getConsoleWindow.Call()
	return windows.HWND(ret)
}

func processAttrForConsole(console windows.HWND) *syscall.SysProcAttr {
	if console != 0 {
		return nil
	}
	return &syscall.SysProcAttr{CreationFlags: windows.CREATE_NO_WINDOW}
}

func WithoutConsole() bool {
	return consoleWindow() == 0
}
