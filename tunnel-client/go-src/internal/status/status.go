package status

import (
	"encoding/json"
	"errors"
	"os"
	"path/filepath"
	"time"

	"github.com/billgone/kailash/tunnel-client/internal/config"
	"github.com/billgone/kailash/tunnel-client/internal/dialpolicy"
	"github.com/billgone/kailash/tunnel-client/internal/i18n"
	"github.com/billgone/kailash/tunnel-client/internal/runstate"
	"github.com/billgone/kailash/tunnel-client/internal/svc"
)

const (
	ConfigValid = "valid"

	ConfigMissing = "missing"

	ConfigInvalid = "invalid"
)

const (
	SvcRunning = "running"

	SvcStopped = "stopped"

	SvcUnknown = "unknown"
)

const SchemaVersion = 1

type Snapshot struct {
	SchemaVersion   int       `json:"schemaVersion"`
	ConfigState     string    `json:"configState"`
	ServiceState    string    `json:"serviceState"`
	ConnectionState string    `json:"connectionState"`
	Server          string    `json:"server"`
	User            string    `json:"user"`
	PasswordSet     bool      `json:"passwordSet"`
	SocksPort       int       `json:"socksPort"`
	RunID           string    `json:"runId"`
	DeniedDials     int       `json:"deniedDials"`
	RestartPending  bool      `json:"restartPending"`
	LastError       string    `json:"lastError"`
	ClientVersion   string    `json:"clientVersion"`
	ChiselVersion   string    `json:"chiselVersion"`
	StateChangedAt  time.Time `json:"stateChangedAt"`
}

func Build(l config.Layout, alive func(pid int) svc.ProcessState, clientVersion, chiselVersion string) (Snapshot, error) {
	return assemble(l, alive, clientVersion, chiselVersion, readLog)
}

func assemble(l config.Layout, alive func(pid int) svc.ProcessState, clientVersion, chiselVersion string,
	logRead func(l config.Layout, runID string) (connection string, denied int, lastError string, err error),
) (Snapshot, error) {
	configState, cfg, err := readConfig(l)
	if err != nil {
		return Snapshot{}, i18n.Errorf("read config: %w", err)
	}

	var (
		serviceState string
		runID        string
		connection   string
		denied       int
		lastError    string
	)

	stopped := false
	unknown := false
	pid, err := runstate.ReadPID(l.StateDir)
	switch {
	case errors.Is(err, runstate.ErrNoPID):

		stopped = true
	case err != nil:
		return Snapshot{}, i18n.Errorf("read run.pid: %w", err)
	default:
		switch alive(pid) {
		case svc.ProcessRunning:

		case svc.ProcessGone:

			stopped = true
		case svc.ProcessUnknown:

			unknown = true
		}
	}

	if unknown {
		serviceState = SvcUnknown

		id, err := runstate.ReadID(l.StateDir)
		switch {
		case errors.Is(err, runstate.ErrNoRun):

		case err != nil:
			return Snapshot{}, i18n.Errorf("read run.id: %w", err)
		default:
			runID = id
		}
		connection = ConnUnknown
	} else if stopped {
		serviceState = SvcStopped

		id, err := runstate.ReadID(l.StateDir)
		switch {
		case errors.Is(err, runstate.ErrNoRun):

		case err != nil:
			return Snapshot{}, i18n.Errorf("read run.id: %w", err)
		default:
			runID = id
		}
		if configState == ConfigValid {
			connection = ConnUnknown
		} else {
			connection = ConnUnconfigured
		}
	} else {
		serviceState = SvcRunning
		id, err := runstate.ReadID(l.StateDir)
		switch {
		case errors.Is(err, runstate.ErrNoRun):

			connection = ConnUnconfigured
		case err != nil:
			return Snapshot{}, i18n.Errorf("read run.id: %w", err)
		default:
			runID = id
			connection, denied, lastError, err = logRead(l, id)
			if err != nil {
				return Snapshot{}, i18n.Errorf("read log: %w", err)
			}
		}
	}

	restartPending := false
	rc, err := runstate.ReadRunConfig(l.StateDir)
	switch {
	case errors.Is(err, runstate.ErrNoConfig):

	case err != nil:
		return Snapshot{}, i18n.Errorf("read run.config: %w", err)
	default:
		if configState == ConfigValid && runSummaryDiffers(cfg, rc) {
			restartPending = true
		}
	}

	snap := Snapshot{
		SchemaVersion:   SchemaVersion,
		ConfigState:     configState,
		ServiceState:    serviceState,
		ConnectionState: connection,
		RunID:           runID,
		DeniedDials:     denied,
		RestartPending:  restartPending,
		ClientVersion:   clientVersion,
		ChiselVersion:   chiselVersion,

		StateChangedAt: inputChangedAt(l),
	}
	if configState == ConfigValid {
		snap.Server = cfg.Server
		snap.User = cfg.User
		snap.PasswordSet = cfg.Password != ""
		snap.SocksPort = cfg.SocksPort
	}

	snap.LastError = lastError
	return snap, nil
}

func readConfig(l config.Layout) (string, *config.Config, error) {
	data, err := os.ReadFile(l.ConfigFileToRead())
	if err != nil {
		if errors.Is(err, os.ErrNotExist) {
			return ConfigMissing, nil, nil
		}
		if errors.Is(err, os.ErrPermission) {
			return ConfigInvalid, nil, nil
		}
		return "", nil, err
	}
	cfg, err := config.Parse(data)
	if err != nil {
		return ConfigInvalid, nil, nil
	}
	if err := dialpolicy.ValidateConfig(cfg); err != nil {
		return ConfigInvalid, nil, nil
	}
	return ConfigValid, cfg, nil
}

func readLog(l config.Layout, runID string) (connection string, denied int, lastError string, err error) {
	ls := NewLogState(runstate.MarkerPrefix + runID)
	if err := feedRotationChain(ls, runstate.MarkerPrefix+runID, l); err != nil {
		return "", 0, "", err
	}
	return ls.Connection, ls.Denied, ls.LastError, nil
}

func inputChangedAt(l config.Layout) time.Time {
	paths := []string{
		l.LogFile,
		l.ConfigFileToRead(),
		filepath.Join(l.StateDir, runstate.IDFile),
		filepath.Join(l.StateDir, runstate.ConfigFile),
	}
	var newest time.Time
	for _, p := range paths {
		st, err := os.Stat(p)
		if err != nil {
			continue
		}
		if st.ModTime().After(newest) {
			newest = st.ModTime()
		}
	}

	return newest.UTC().Truncate(time.Second)
}

func runSummaryDiffers(cfg *config.Config, rc runstate.RunConfig) bool {
	if cfg.Server != rc.Server || cfg.SocksPort != rc.SocksPort {
		return true
	}
	if len(cfg.ExtraDialTargets) != len(rc.ExtraDialTargets) {
		return true
	}
	for i, target := range cfg.ExtraDialTargets {
		if target != rc.ExtraDialTargets[i] {
			return true
		}
	}
	return false
}

func (s Snapshot) JSON() []byte {
	b, err := json.Marshal(s)
	if err != nil {
		panic("status: " + i18n.Tr("Snapshot cannot be serialized") + ": " + err.Error())
	}
	return append(b, '\n')
}
