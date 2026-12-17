//go:build windows

package svc

import (
	"strings"

	"golang.org/x/sys/windows"
)

func ProcessAliveState(pid int, expected ...string) ProcessState {
	handle, err := windows.OpenProcess(windows.PROCESS_QUERY_LIMITED_INFORMATION, false, uint32(pid))
	if err != nil {
		return ProcessGone
	}

	defer func() { _ = windows.CloseHandle(handle) }()

	var buf [windows.MAX_LONG_PATH]uint16
	size := uint32(len(buf))
	if err := windows.QueryFullProcessImageName(handle, 0, &buf[0], &size); err != nil {
		return ProcessUnknown
	}

	actual := strings.TrimPrefix(windows.UTF16ToString(buf[:size]), `\\?\`)

	for _, expect := range expected {
		if strings.EqualFold(actual, expect) {
			return ProcessRunning
		}
	}
	return ProcessGone
}
