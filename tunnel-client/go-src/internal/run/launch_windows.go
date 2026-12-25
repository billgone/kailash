//go:build windows

package run

import (
	"errors"
	"fmt"
	"os"
	"os/exec"

	"golang.org/x/sys/windows"

	"github.com/billgone/kailash/tunnel-client/internal/i18n"
	"github.com/billgone/kailash/tunnel-client/internal/procattr"
)

func Launch(p *Prepared) error {
	if err := checkChiselExecutable(p.Cmd); err != nil {
		fmt.Fprintf(os.Stderr, "%v\n", err)
		os.Exit(1)
	}

	job, err := createKillOnCloseJob()
	if err != nil {
		fmt.Fprintf(os.Stderr, "%v\n", err)
		os.Exit(1)
	}

	cmd := exec.Command(p.Cmd, p.Args...)
	cmd.SysProcAttr = procattr.ProcessAttr()
	cmd.Stdout = p.LogFile
	cmd.Stderr = p.LogFile
	cmd.Env = p.Env

	if err := cmd.Start(); err != nil {
		windows.CloseHandle(job)
		fmt.Fprintf(os.Stderr, "%s: %v\n", i18n.Tr("failed to start chisel"), err)
		os.Exit(1)
	}

	if err := assignChildToJob(job, cmd.Process.Pid); err != nil {
		_ = cmd.Process.Kill()
		_ = cmd.Wait()
		windows.CloseHandle(job)
		fmt.Fprintf(os.Stderr, "%v\n", err)
		os.Exit(1)
	}

	err = cmd.Wait()

	_ = windows.CloseHandle(job)
	if err == nil {
		os.Exit(0)
	}
	var exitErr *exec.ExitError
	if errors.As(err, &exitErr) {
		os.Exit(exitErr.ExitCode())
	}

	fmt.Fprintf(os.Stderr, "%s: %v\n", i18n.Tr("failed to wait for chisel to exit"), err)
	os.Exit(1)
	return nil
}
