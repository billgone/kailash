//go:build linux

package run

import (
	"syscall"

	"github.com/billgone/kailash/tunnel-client/internal/i18n"
)

func Launch(p *Prepared) error {
	if err := checkChiselExecutable(p.Cmd); err != nil {
		return err
	}
	fd := int(p.LogFile.Fd())
	if err := syscall.Dup3(fd, 1, 0); err != nil {
		return i18n.Errorf("dup log file to stdout: %w", err)
	}
	if err := syscall.Dup3(fd, 2, 0); err != nil {
		return i18n.Errorf("dup log file to stderr: %w", err)
	}

	return syscall.Exec(p.Cmd, append([]string{p.Cmd}, p.Args...), p.Env)
}
