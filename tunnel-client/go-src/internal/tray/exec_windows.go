//go:build windows

package tray

import (
	"bytes"
	"os"
	"os/exec"
	"syscall"

	"golang.org/x/sys/windows"
)

const cliFilename = "kailash-tunnel-client.exe"

func installedCLIPath() string { return "" }

func newCommand(path string, args []string, stdin []byte) *exec.Cmd {
	cmd := exec.Command(path, args...)

	cmd.SysProcAttr = &syscall.SysProcAttr{CreationFlags: windows.CREATE_NO_WINDOW}
	if stdin != nil {
		cmd.Stdin = bytes.NewReader(stdin)
	}
	return cmd
}

func cliCandidateExists(path string) bool {
	info, err := os.Stat(path)
	return err == nil && info.Mode().IsRegular()
}
