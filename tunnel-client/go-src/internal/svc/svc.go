package svc

import (
	"context"
	"errors"
	"os/exec"
	"time"

	"github.com/billgone/kailash/tunnel-client/internal/config"
	"github.com/billgone/kailash/tunnel-client/internal/i18n"
	"github.com/billgone/kailash/tunnel-client/internal/procattr"
)

type Manager interface {
	Running() (bool, error)

	Enabled() (bool, error)

	SetAutostart(on bool) error

	Start() error

	Stop() error

	Restart() error

	CanControl() (bool, error)
}

func New(l config.Layout) (Manager, error) {
	return newPlatformManager(l)
}

const CallTimeout = 30 * time.Second

const UIBinName = "kailash-tunnel-client-ui"

type cmdRunner func(timeout time.Duration, name string, args ...string) (code int, output string, err error)

type trError struct{ key string }

func (e *trError) Error() string { return i18n.Tr(e.key) }

var ErrUnitMissing = &trError{"unit/task does not exist"}

var errNotInstalled = &trError{"service manager executable not found"}

func RunCommand(timeout time.Duration, name string, args ...string) (code int, output string, err error) {
	ctx, cancel := context.WithTimeout(context.Background(), timeout)
	defer cancel()
	cmd := exec.CommandContext(ctx, name, args...)
	cmd.SysProcAttr = procattr.ProcessAttr()

	cmd.WaitDelay = 2 * time.Second
	out, err := cmd.CombinedOutput()
	var exitErr *exec.ExitError
	switch {
	case err == nil:
		return 0, string(out), nil
	case ctx.Err() != nil:

		return -1, string(out), i18n.Errorf("service manager did not respond within %v (command %s)", timeout, name)
	case errors.As(err, &exitErr):

		return exitErr.ExitCode(), string(out), nil
	case errors.Is(err, exec.ErrNotFound):
		return -1, string(out), i18n.Errorf("%w: %s", errNotInstalled, name)
	default:
		return -1, string(out), i18n.Errorf("failed to run %s: %w", name, err)
	}
}
