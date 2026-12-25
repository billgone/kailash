package svc

import (
	"errors"
	"os"
	"path/filepath"
	"time"

	"github.com/billgone/kailash/tunnel-client/internal/i18n"
)

const retryInterval = 50 * time.Millisecond

var ErrBusy = &trError{"another control operation is in progress"}

var errLockHeld = &trError{"lock held by another process"}

func Acquire(lockFile string, wait time.Duration) (release func(), err error) {
	dir := filepath.Dir(lockFile)
	if _, err := os.Stat(dir); err != nil {
		if err := os.MkdirAll(dir, 0o700); err != nil {
			return nil, i18n.Errorf("failed to create state dir: %w", err)
		}

		if err := os.Chmod(dir, 0o700); err != nil {
			return nil, i18n.Errorf("failed to fix state dir permissions: %w", err)
		}
	}

	f, err := os.OpenFile(lockFile, os.O_CREATE|os.O_RDWR, 0o600)
	if os.IsPermission(err) {
		if fi, statErr := os.Stat(lockFile); statErr == nil && fi.Mode().Perm() != 0o600 {
			if chmodErr := os.Chmod(lockFile, 0o600); chmodErr != nil {
				return nil, i18n.Errorf("failed to open lock file: %w (chmod retry also failed: %v)", err, chmodErr)
			}
			f, err = os.OpenFile(lockFile, os.O_CREATE|os.O_RDWR, 0o600)
		}
	}
	if err != nil {
		return nil, i18n.Errorf("failed to open lock file: %w", err)
	}

	if err := f.Chmod(0o600); err != nil {
		f.Close()
		return nil, i18n.Errorf("failed to fix lock file permissions: %w", err)
	}

	deadline := time.Now().Add(wait)
	for {
		err := lockExclusive(f)
		if err == nil {
			return func() { unlockExclusive(f); f.Close() }, nil
		}
		if !errors.Is(err, errLockHeld) {
			f.Close()
			return nil, i18n.Errorf("failed to acquire lock: %w", err)
		}

		if wait <= 0 || !time.Now().Before(deadline) {
			f.Close()
			return nil, i18n.Errorf("%w (waited %v)", ErrBusy, wait)
		}
		time.Sleep(retryInterval)
	}
}
