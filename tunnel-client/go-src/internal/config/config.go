package config

import (
	"bytes"
	"errors"
	"net"
	"regexp"
	"strconv"
	"strings"
	"unicode"
	"unicode/utf8"

	"github.com/billgone/kailash/tunnel-client/internal/i18n"
)

const (
	KeyServer           = "KAILASH_TUNNEL_SERVER"
	KeyUser             = "KAILASH_CLIENT_USER"
	KeyPassword         = "KAILASH_CLIENT_PASSWORD"
	KeySocksPort        = "KAILASH_SOCKS_PORT"
	KeyExtraDialTargets = "KAILASH_EXTRA_DIAL_TARGETS"
)

var knownKeys = map[string]bool{
	KeyServer:           true,
	KeyUser:             true,
	KeyPassword:         true,
	KeySocksPort:        true,
	KeyExtraDialTargets: true,
}

type Config struct {
	Server           string
	User             string
	Password         string
	SocksPort        int
	ExtraDialTargets []string
}

type ValidationError struct {
	Key    string
	Reason string
}

func (e *ValidationError) Error() string {
	if e.Key == "" {
		return e.Reason
	}
	return e.Key + ": " + e.Reason
}

var utf8BOM = []byte{0xEF, 0xBB, 0xBF}

const (
	maxUserLen            = 128
	maxPasswordLen        = 1024
	maxServerLen          = 512
	maxExtraDialTargets   = 64
	maxExtraDialTargetLen = 256
)

var logCriticalFragments = []string{
	"client",
	"Connection error: ",
	"Authentication failed",
	"Config verification",
	"Connected (Latency ",
	"Connecting to ",
	"Disconnected",
	"Give up",
	"Cancelled",
	"Retrying in ",
	"[dial-policy] denied ",
}

var serverHostPattern = regexp.MustCompile(`^[A-Za-z0-9][A-Za-z0-9._-]*$`)

func Parse(src []byte) (*Config, error) {
	if bytes.HasPrefix(src, utf8BOM) {
		return nil, &ValidationError{Reason: i18n.Tr("the file starts with a UTF-8 BOM, which is not allowed in the configuration file")}
	}
	if !utf8.Valid(src) {
		return nil, &ValidationError{Reason: i18n.Tr("the file is not valid UTF-8")}
	}

	if !bytes.ContainsRune(src, '\n') && bytes.ContainsRune(src, '\r') {
		return nil, &ValidationError{Reason: i18n.Tr("the configuration file uses CR line endings (classic Mac format); use LF or CRLF instead")}
	}

	values := make(map[string]string, len(knownKeys))
	for i, line := range strings.Split(string(src), "\n") {
		line = strings.TrimSuffix(line, "\r")
		trimmed := strings.TrimLeftFunc(line, unicode.IsSpace)
		if trimmed == "" || strings.HasPrefix(trimmed, "#") {
			continue
		}
		eq := strings.IndexByte(line, '=')
		if eq < 0 {
			reason := i18n.Trf("line %d is missing '=' (each line must be in key=value form)", i+1)
			return nil, &ValidationError{Reason: reason}
		}
		key := line[:eq]
		val := line[eq+1:]
		if !knownKeys[key] {
			reason := i18n.Trf("line %d has an unrecognized configuration key", i+1)
			return nil, &ValidationError{Reason: reason}
		}
		if _, dup := values[key]; dup {
			return nil, &ValidationError{Key: key, Reason: i18n.Tr("duplicate configuration key")}
		}
		values[key] = val
	}

	cfg := &Config{ExtraDialTargets: []string{}}

	for _, k := range []string{KeyServer, KeyUser, KeyPassword, KeySocksPort} {
		v, ok := values[k]
		if !ok {
			return nil, &ValidationError{Key: k, Reason: i18n.Tr("required configuration key is missing")}
		}
		if v == "" {
			return nil, &ValidationError{Key: k, Reason: i18n.Tr("the value must not be empty")}
		}
	}

	cfg.Server = values[KeyServer]
	cfg.User = values[KeyUser]
	cfg.Password = values[KeyPassword]
	socksPort, err := parsePortString(values[KeySocksPort])
	if err != nil {
		return nil, &ValidationError{Key: KeySocksPort, Reason: err.Error()}
	}
	cfg.SocksPort = int(socksPort)

	if raw, ok := values[KeyExtraDialTargets]; ok {
		for _, item := range strings.Split(raw, ",") {
			item = strings.TrimSpace(item)
			if item == "" {
				continue
			}
			cfg.ExtraDialTargets = append(cfg.ExtraDialTargets, item)
		}
	}

	return cfg, Validate(cfg)
}

func Validate(cfg *Config) error {
	if cfg.Server == "" {
		return &ValidationError{Key: KeyServer, Reason: i18n.Tr("the value must not be empty")}
	}
	if cfg.User == "" {
		return &ValidationError{Key: KeyUser, Reason: i18n.Tr("the value must not be empty")}
	}
	if cfg.Password == "" {
		return &ValidationError{Key: KeyPassword, Reason: i18n.Tr("the value must not be empty")}
	}

	if err := validateServer(cfg.Server); err != nil {
		return err
	}

	if strings.Contains(cfg.User, ":") {
		return &ValidationError{Key: KeyUser, Reason: i18n.Tr("the user name must not contain a colon")}
	}
	if strings.ContainsAny(cfg.User, "\r\n\x00") {
		return &ValidationError{Key: KeyUser, Reason: i18n.Tr("the user name must not contain carriage return, line feed or NUL characters")}
	}

	if strings.ContainsAny(cfg.Password, "\r\n\x00") {
		return &ValidationError{Key: KeyPassword, Reason: i18n.Tr("the password must not contain carriage return, line feed or NUL characters")}
	}
	if conflictsWithLogFragments(cfg.Password) {
		return &ValidationError{Key: KeyPassword, Reason: i18n.Tr("the password contains a keyword that collides with fixed tunnel log fragments (log redaction would break state detection); use a different password")}
	}

	if cfg.SocksPort < 1 || cfg.SocksPort > 65535 {
		return &ValidationError{Key: KeySocksPort, Reason: i18n.Tr("the port is out of range (must be 1 to 65535)")}
	}

	if len(cfg.User) > maxUserLen {
		return &ValidationError{Key: KeyUser, Reason: i18n.Trf("the length exceeds the limit (%d)", maxUserLen)}
	}
	if len(cfg.Password) > maxPasswordLen {
		return &ValidationError{Key: KeyPassword, Reason: i18n.Trf("the length exceeds the limit (%d)", maxPasswordLen)}
	}
	if len(cfg.Server) > maxServerLen {
		return &ValidationError{Key: KeyServer, Reason: i18n.Trf("the length exceeds the limit (%d)", maxServerLen)}
	}
	if len(cfg.ExtraDialTargets) > maxExtraDialTargets {
		return &ValidationError{Key: KeyExtraDialTargets, Reason: i18n.Trf("the count exceeds the limit (%d)", maxExtraDialTargets)}
	}
	for _, item := range cfg.ExtraDialTargets {
		if len(strings.TrimSpace(item)) > maxExtraDialTargetLen {
			return &ValidationError{Key: KeyExtraDialTargets, Reason: i18n.Trf("the length exceeds the limit (%d)", maxExtraDialTargetLen)}
		}
	}
	return nil
}

func conflictsWithLogFragments(password string) bool {
	for _, f := range logCriticalFragments {
		if strings.Contains(password, f) || strings.Contains(f, password) {
			return true
		}
	}
	return false
}

func parsePortString(s string) (uint64, error) {
	port, err := strconv.ParseUint(s, 10, 64)
	if err != nil {
		var numErr *strconv.NumError
		if errors.As(err, &numErr) && numErr.Err == strconv.ErrRange {
			return 0, i18n.Errorf("the port is out of range (must be 1 to 65535)")
		}
		return 0, i18n.Errorf("the port must be a decimal number (1 to 65535)")
	}
	if port < 1 || port > 65535 {
		return 0, i18n.Errorf("the port is out of range (must be 1 to 65535)")
	}
	return port, nil
}

func validateServer(v string) error {
	const shape = "the server address must be in host:port form"
	if strings.Contains(v, "://") {
		reason := i18n.Tr("the server address must be in host:port form without a scheme (do not write http:// or https://)")
		return &ValidationError{Key: KeyServer, Reason: reason}
	}
	if strings.ContainsAny(v, "/") {
		reason := i18n.Tr("the server address must be in host:port form without a path")
		return &ValidationError{Key: KeyServer, Reason: reason}
	}
	if strings.ContainsAny(v, "?") {
		reason := i18n.Tr("the server address must be in host:port form without a query string")
		return &ValidationError{Key: KeyServer, Reason: reason}
	}
	if strings.ContainsAny(v, "@") {
		reason := i18n.Tr("the server address must be in host:port form without user info")
		return &ValidationError{Key: KeyServer, Reason: reason}
	}
	if strings.ContainsFunc(v, unicode.IsSpace) {
		reason := i18n.Tr("the server address must be in host:port form without whitespace")
		return &ValidationError{Key: KeyServer, Reason: reason}
	}

	var host, port string
	if strings.HasPrefix(v, "[") {
		i := strings.LastIndex(v, "]:")
		if i < 0 {
			reason := i18n.Tr("the server address must be in host:port form; an IPv6 address must be written as [IPv6-address]:port")
			return &ValidationError{Key: KeyServer, Reason: reason}
		}
		host = v[1:i]
		if host == "" {
			reason := i18n.Tr("the server address must be in host:port form; the IPv6 address inside the brackets must not be empty")
			return &ValidationError{Key: KeyServer, Reason: reason}
		}
		if strings.ContainsAny(host, "[]") {
			reason := i18n.Tr("the server address must be in host:port form; the brackets must be paired and enclose only the IPv6 address")
			return &ValidationError{Key: KeyServer, Reason: reason}
		}

		if ip := net.ParseIP(host); ip == nil || !strings.Contains(host, ":") || strings.Contains(host, "%") {
			reason := i18n.Tr("the server address must be in host:port form; the value inside the brackets must be an IPv6 address")
			return &ValidationError{Key: KeyServer, Reason: reason}
		}
		port = v[i+2:]
	} else {
		n := strings.Count(v, ":")
		if n == 0 {
			reason := i18n.Tr("the server address must be in host:port form; the port is missing")
			return &ValidationError{Key: KeyServer, Reason: reason}
		}
		if n > 1 {
			reason := i18n.Tr("the server address must be in host:port form; an IPv6 address must be enclosed in brackets (e.g. [2001:db8::1]:49100)")
			return &ValidationError{Key: KeyServer, Reason: reason}
		}
		host, port, _ = strings.Cut(v, ":")
		if host == "" {
			reason := i18n.Tr("the server address must be in host:port form; the host part must not be empty")
			return &ValidationError{Key: KeyServer, Reason: reason}
		}
		if !serverHostPattern.MatchString(host) {
			reason := i18n.Tr("the server address must be in host:port form; the host name may only contain letters, digits, dots, hyphens and underscores")
			return &ValidationError{Key: KeyServer, Reason: reason}
		}
	}
	if _, err := parsePortString(port); err != nil {
		return &ValidationError{Key: KeyServer, Reason: i18n.Tr(shape) + ": " + err.Error()}
	}
	return nil
}
