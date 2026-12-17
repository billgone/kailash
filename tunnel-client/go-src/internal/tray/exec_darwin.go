//go:build darwin

package tray

import (
	"bytes"
	"os"
	"os/exec"
)

const cliFilename = "kailash-tunnel-client"

func installedCLIPath() string { return "" }

func newCommand(path string, args []string, stdin []byte) *exec.Cmd {
	cmd := exec.Command(path, args...)
	cmd.SysProcAttr = nil
	if stdin != nil {
		cmd.Stdin = bytes.NewReader(stdin)
	}
	return cmd
}

func cliCandidateExists(path string) bool {
	info, err := os.Stat(path)
	return err == nil && info.Mode().IsRegular() && info.Mode().Perm()&0o111 != 0
}
