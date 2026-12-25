package tray

import (
	"bytes"
	"errors"
	"io/fs"
	"os"
	"os/exec"
	"path/filepath"
	"strings"

	"github.com/billgone/kailash/tunnel-client/internal/i18n"
)

type ExecRunner struct {
	CLIPath string
}

func NewExecRunner() (*ExecRunner, error) {
	path, err := FindCLI()
	if err != nil {
		return nil, err
	}
	return &ExecRunner{CLIPath: path}, nil
}

func FindCLI() (string, error) {
	return findCLI(os.Executable, exec.LookPath)
}

func findCLI(executable func() (string, error), lookPath func(string) (string, error)) (string, error) {
	if path, err := executable(); err == nil {
		candidate := filepath.Join(filepath.Dir(path), cliFilename)
		if cliCandidateExists(candidate) {
			return candidate, nil
		}
	}
	path, err := lookPath(cliFilename)
	if err == nil {
		return path, nil
	}
	if candidate := installedCLIPath(); candidate != "" && cliCandidateExists(candidate) {
		return candidate, nil
	}
	return "", i18n.Errorf("kailash-tunnel-client not found (looked in the tray directory, PATH and the Linux user-level install location): %w", err)
}

func (r *ExecRunner) Run(args []string, stdin []byte) (int, []byte, error) {
	cmd := newCommand(r.CLIPath, args, stdin)
	var stdout, stderr bytes.Buffer
	cmd.Stdout = &stdout
	cmd.Stderr = &stderr
	if err := cmd.Start(); err != nil {
		if errors.Is(err, exec.ErrNotFound) || errors.Is(err, fs.ErrNotExist) {
			return -1, nil, i18n.Errorf("kailash-tunnel-client not found: %w", err)
		}
		return -1, nil, i18n.Errorf("start kailash-tunnel-client: %w", err)
	}
	if err := cmd.Wait(); err != nil {
		var exitErr *exec.ExitError
		if errors.As(err, &exitErr) {
			detail := strings.TrimSpace(stderr.String())
			if detail == "" {
				detail = err.Error()
			}
			return exitErr.ExitCode(), stdout.Bytes(), errors.New(detail)
		}
		return -1, stdout.Bytes(), i18n.Errorf("wait for kailash-tunnel-client: %w", err)
	}
	return 0, stdout.Bytes(), nil
}
