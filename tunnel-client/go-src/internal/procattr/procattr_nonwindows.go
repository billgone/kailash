//go:build !windows

package procattr

import "syscall"

func ProcessAttr() *syscall.SysProcAttr { return nil }

func WithoutConsole() bool { return false }
