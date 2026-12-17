//go:build !windows

package svc

import (
	"errors"
	"syscall"
)

func processExists(pid int) bool {
	err := syscall.Kill(pid, 0)
	switch {
	case err == nil:

		return true
	case errors.Is(err, syscall.ESRCH):

		return false
	default:

		return true
	}
}
