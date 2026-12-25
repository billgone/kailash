package svc

import (
	"errors"
	"path/filepath"
	"time"

	"github.com/billgone/kailash/tunnel-client/internal/config"
	"github.com/billgone/kailash/tunnel-client/internal/dialpolicy"
	"github.com/billgone/kailash/tunnel-client/internal/i18n"
	"github.com/billgone/kailash/tunnel-client/internal/runstate"
)

var ControlLockWait = 10 * time.Second

var confirmWait = 15 * time.Second

const pollInterval = 250 * time.Millisecond

type ConfigureResult struct {
	ConfigSaved bool
	Restarted   bool
	NewRunID    string
	FailStep    string
	Err         error
}

func (r ConfigureResult) ExitCode() int {
	switch r.FailStep {
	case "validate":
		return 20
	case "save":
		return 21
	case "restart", "running":
		return 22
	case "confirm":
		return 23
	case "control":
		return 1
	default:
		return 0
	}
}

func Configure(l config.Layout, m Manager, newConfig []byte) ConfigureResult {
	if err := requireControl(m); err != nil {
		return ConfigureResult{FailStep: "control", Err: err}
	}

	release, err := Acquire(l.LockFile, ControlLockWait)
	if err != nil {
		return ConfigureResult{FailStep: "control", Err: err}
	}
	defer release()

	cfg, err := config.Parse(newConfig)
	if err == nil {
		err = dialpolicy.ValidateConfig(cfg)
	}
	if err != nil {
		return ConfigureResult{FailStep: "validate", Err: err}
	}

	var savedBut *config.SavedButError
	if err := saveConfig(l, cfg); err != nil {
		if !errors.As(err, &savedBut) {
			return ConfigureResult{FailStep: "save", Err: err}
		}
	}

	running, err := m.Running()
	if err != nil {
		if errors.Is(err, ErrUnitMissing) {
			return withSavedBut(ConfigureResult{ConfigSaved: true}, savedBut)
		}
		return withSavedBut(ConfigureResult{ConfigSaved: true, FailStep: "running", Err: err}, savedBut)
	}
	if !running {
		return withSavedBut(ConfigureResult{ConfigSaved: true}, savedBut)
	}

	oldID, _ := runstate.ReadID(l.StateDir)
	if err := m.Restart(); err != nil {
		return withSavedBut(ConfigureResult{ConfigSaved: true, FailStep: "restart", Err: err}, savedBut)
	}

	newID := waitForNewRunID(l.StateDir, oldID)
	if newID == "" {
		return withSavedBut(ConfigureResult{
			ConfigSaved: true,
			FailStep:    "confirm",
			Err: i18n.Errorf("config saved and restart issued, but no new run id appeared within %v -- the background program may be slow to start; check status for the actual state",
				confirmWait),
		}, savedBut)
	}
	return withSavedBut(ConfigureResult{ConfigSaved: true, Restarted: true, NewRunID: newID}, savedBut)
}

func withSavedBut(res ConfigureResult, savedBut *config.SavedButError) ConfigureResult {
	if savedBut == nil {
		return res
	}
	if res.Err != nil {
		res.Err = errors.Join(savedBut, res.Err)
		return res
	}
	res.Err = savedBut
	res.FailStep = "save"
	return res
}

func Start(l config.Layout, m Manager) error {
	if err := requireControl(m); err != nil {
		return err
	}
	release, err := Acquire(l.LockFile, ControlLockWait)
	if err != nil {
		return err
	}
	defer release()
	return m.Start()
}

func Stop(l config.Layout, m Manager) error {
	if err := requireControl(m); err != nil {
		return err
	}
	release, err := Acquire(l.LockFile, ControlLockWait)
	if err != nil {
		return err
	}
	defer release()
	return m.Stop()
}

func Restart(l config.Layout, m Manager) error {
	if err := requireControl(m); err != nil {
		return err
	}
	release, err := Acquire(l.LockFile, ControlLockWait)
	if err != nil {
		return err
	}
	defer release()
	return m.Restart()
}

func requireControl(m Manager) error {
	can, err := m.CanControl()
	if err != nil {
		return i18n.Errorf("cannot verify control permission of the current user: %w", err)
	}
	if !can {
		return errors.New(i18n.Tr("the current user is not allowed to do this operation (system-level install requires root)"))
	}
	return nil
}

func saveConfig(l config.Layout, cfg *config.Config) error {
	if l.System {
		return config.SaveSystemConfig(l.ConfigFile, cfg)
	}
	return config.Save(filepath.Dir(l.ConfigFile), cfg)
}

func waitForNewRunID(stateDir, oldID string) string {
	deadline := time.Now().Add(confirmWait)
	for {
		id, err := runstate.ReadID(stateDir)
		if err == nil && id != "" && id != oldID {
			return id
		}
		if !time.Now().Before(deadline) {
			return ""
		}
		time.Sleep(pollInterval)
	}
}
