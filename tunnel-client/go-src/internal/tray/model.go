package tray

import (
	"encoding/json"

	"github.com/billgone/kailash/tunnel-client/internal/i18n"
)

type cliTooNewError struct{}

func (cliTooNewError) Error() string {
	return i18n.Tr("the CLI protocol version is newer than this tray; the tray needs an update")
}

var ErrCLITooNew error = cliTooNewError{}

type Status struct {
	SchemaVersion   int
	ConfigState     string
	ServiceState    string
	ConnectionState string
	Server          string
	SocksPort       int
	DeniedDials     int
	RestartPending  bool
	LastError       string
	ClientVersion   string
	ChiselVersion   string
	User            string
	PasswordSet     bool
}

type Color int

const (
	Red Color = iota
	Yellow
	Green
)

type Display struct {
	Color      Color
	StatusText string
	Notice     string
}

type statusFields struct {
	SchemaVersion   *int    `json:"schemaVersion"`
	ConfigState     *string `json:"configState"`
	ServiceState    *string `json:"serviceState"`
	ConnectionState *string `json:"connectionState"`
	Server          *string `json:"server"`
	SocksPort       *int    `json:"socksPort"`
	DeniedDials     *int    `json:"deniedDials"`
	RestartPending  *bool   `json:"restartPending"`
	LastError       *string `json:"lastError"`
	ClientVersion   *string `json:"clientVersion"`
	User            *string `json:"user"`
	PasswordSet     *bool   `json:"passwordSet"`
	RunID           *string `json:"runId"`
	ChiselVersion   *string `json:"chiselVersion"`
	StateChangedAt  *string `json:"stateChangedAt"`
}

func ParseStatus(line []byte) (Status, error) {
	var version struct {
		SchemaVersion *int `json:"schemaVersion"`
	}
	if err := json.Unmarshal(line, &version); err != nil {
		return Status{}, i18n.Errorf("parse status JSON: %w", err)
	}
	if version.SchemaVersion != nil && *version.SchemaVersion > 1 {
		return Status{}, ErrCLITooNew
	}

	var fields statusFields
	if err := json.Unmarshal(line, &fields); err != nil {
		return Status{}, i18n.Errorf("parse status JSON: %w", err)
	}

	missing := make([]string, 0, 13)
	if fields.SchemaVersion == nil {
		missing = append(missing, "schemaVersion")
	}
	if fields.ConfigState == nil {
		missing = append(missing, "configState")
	}
	if fields.ServiceState == nil {
		missing = append(missing, "serviceState")
	}
	if fields.ConnectionState == nil {
		missing = append(missing, "connectionState")
	}
	if fields.Server == nil {
		missing = append(missing, "server")
	}
	if fields.SocksPort == nil {
		missing = append(missing, "socksPort")
	}
	if fields.DeniedDials == nil {
		missing = append(missing, "deniedDials")
	}
	if fields.RestartPending == nil {
		missing = append(missing, "restartPending")
	}
	if fields.LastError == nil {
		missing = append(missing, "lastError")
	}
	if fields.ClientVersion == nil {
		missing = append(missing, "clientVersion")
	}
	if fields.RunID == nil {
		missing = append(missing, "runId")
	}
	if fields.User == nil {
		missing = append(missing, "user")
	}
	if fields.PasswordSet == nil {
		missing = append(missing, "passwordSet")
	}
	if fields.ChiselVersion == nil {
		missing = append(missing, "chiselVersion")
	}
	if fields.StateChangedAt == nil {
		missing = append(missing, "stateChangedAt")
	}
	if len(missing) > 0 {
		return Status{}, i18n.Errorf("status JSON is missing fields: %v", missing)
	}
	if *fields.SchemaVersion < 1 {
		return Status{}, i18n.Errorf("status JSON schemaVersion %d is not supported", *fields.SchemaVersion)
	}

	return Status{
		SchemaVersion:   *fields.SchemaVersion,
		ConfigState:     *fields.ConfigState,
		ServiceState:    *fields.ServiceState,
		ConnectionState: *fields.ConnectionState,
		Server:          *fields.Server,
		SocksPort:       *fields.SocksPort,
		DeniedDials:     *fields.DeniedDials,
		RestartPending:  *fields.RestartPending,
		LastError:       *fields.LastError,
		ClientVersion:   *fields.ClientVersion,
		User:            *fields.User,
		PasswordSet:     *fields.PasswordSet,
		ChiselVersion:   *fields.ChiselVersion,
	}, nil
}

func Decide(s Status) Display {
	d := Display{
		Color:      Yellow,
		StatusText: statusText(s),
		Notice:     notice(s),
	}

	switch {
	case s.ConfigState == "missing" || s.ConfigState == "invalid":
		d.Color = Red
	case s.ServiceState == "stopped" || s.ServiceState == "unknown":
		d.Color = Red
	case s.ConnectionState == "connected":
		d.Color = Green
	}
	return d
}

func statusText(s Status) string {
	switch {
	case s.ConfigState == "missing":
		return i18n.Tr("Not configured yet")
	case s.ConfigState == "invalid":
		return i18n.Tr("Problem with the config file")
	case s.ServiceState == "stopped":
		return i18n.Tr("Background program is not running")
	case s.ServiceState == "unknown":
		return i18n.Tr("Background program state unknown")
	}

	switch s.ConnectionState {
	case "connected":
		return i18n.Trf("Connected to %s", s.Server)
	case "starting":
		return i18n.Tr("Connecting")
	case "disconnected":
		return i18n.Tr("Disconnected")
	case "unconfigured":
		return i18n.Tr("Not connected yet")
	case "unknown":
		return i18n.Tr("Connection state unknown")
	default:
		return i18n.Tr("State unknown")
	}
}

func notice(s Status) string {
	switch {
	case s.ConfigState == "missing":
		return i18n.Tr("Not configured yet — click here to get started")
	case s.ConfigState == "invalid":
		if s.LastError == "" {
			return i18n.Tr("Problem with the config file")
		}
		return i18n.Trf("Problem with the config file: %s", s.LastError)
	case s.ServiceState == "stopped":
		return i18n.Tr("Background program is not running")
	case s.RestartPending:
		return i18n.Tr("Configuration changed; it takes effect after restart")
	default:
		return ""
	}
}
