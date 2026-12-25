package check

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"io"
	"net"
	"strings"
	"time"
	"unicode/utf8"

	"github.com/billgone/kailash/tunnel-client/internal/config"
	"github.com/billgone/kailash/tunnel-client/internal/dialpolicy"
	"github.com/billgone/kailash/tunnel-client/internal/i18n"
	"github.com/billgone/kailash/tunnel-client/internal/run"
	"github.com/billgone/kailash/tunnel-client/internal/runstate"
	"github.com/billgone/kailash/tunnel-client/internal/status"
)

type Result struct {
	Valid     bool   `json:"valid"`
	Reachable bool   `json:"reachable"`
	Error     string `json:"error"`
}

func (r Result) ExitCode() int {
	switch {
	case !r.Valid:
		return 20
	case !r.Reachable:
		return 24
	default:
		return 0
	}
}

var checkTimeout = 30 * time.Second

var startTemporary = run.StartTemporary

type stdinInput struct {
	Server           string   `json:"server"`
	User             string   `json:"user"`
	Password         string   `json:"password"`
	SocksPort        int      `json:"socksPort"`
	ExtraDialTargets []string `json:"extraDialTargets"`
}

func ValidateDraft(draft *config.Config) error {
	draft.ExtraDialTargets = normalizeTargets(draft.ExtraDialTargets)
	if err := config.Validate(draft); err != nil {
		return err
	}
	return dialpolicy.ValidateConfig(draft)
}

func Run(ctx context.Context, input []byte) (Result, error) {
	draft, ok := StdinJSON(input)
	if !ok {
		return Result{Error: i18n.Tr("invalid input JSON")}, nil
	}
	if err := ValidateDraft(draft); err != nil {
		return Result{Error: err.Error()}, nil
	}

	port, err := freePort()
	if err != nil {
		return Result{}, i18n.Errorf("picking a free port: %w", err)
	}

	draft.SocksPort = port

	trialCtx, cancelTrial := context.WithTimeout(ctx, checkTimeout)
	defer cancelTrial()
	id, lines, stop, err := startTemporary(trialCtx, draft, port)
	if err != nil {
		var startErr *run.StartError
		if errors.As(err, &startErr) {
			if ctx.Err() != nil {
				return Result{}, ctx.Err()
			}
			if errors.Is(startErr, context.DeadlineExceeded) {
				return Result{Valid: true, Error: i18n.Tr("connection timed out")}, nil
			}

			return Result{Valid: true, Error: startErr.Message}, nil
		}
		return Result{}, err
	}
	defer stop()

	res := Result{Valid: true}
	ls := status.NewLogState(runstate.MarkerPrefix + id)
await:
	for {
		select {
		case line, open := <-lines:
			if !open {
				if ls.LastError != "" {
					res.Error = ls.LastError
				} else {
					res.Error = i18n.Tr("connection failed without an error message")
				}
				break await
			}
			ls.Feed(line)
			if ls.Connection == status.ConnConnected {
				res.Reachable = true
				break await
			}
			if ls.Connection == status.ConnDisconnected && ls.LastError != "" {
				res.Error = ls.LastError
				break await
			}
		case <-trialCtx.Done():
			if ctx.Err() != nil {
				return Result{}, ctx.Err()
			}
			res.Error = i18n.Tr("connection timed out")
			break await
		}
	}

	if res.Error == i18n.Tr(status.ServerRejectedText) {
		res.Error += i18n.Tr(serverRejectedHint)
	}
	return res, nil
}

func StdinJSON(input []byte) (*config.Config, bool) {
	if !utf8.Valid(input) {
		return nil, false
	}
	dec := json.NewDecoder(bytes.NewReader(input))

	var in stdinInput
	fields := map[string]any{
		"server":           &in.Server,
		"user":             &in.User,
		"password":         &in.Password,
		"socksPort":        &in.SocksPort,
		"extraDialTargets": &in.ExtraDialTargets,
	}
	seen := make(map[string]bool, len(fields))

	tok, err := dec.Token()
	if err != nil {
		return nil, false
	}
	if d, is := tok.(json.Delim); !is || d != '{' {
		return nil, false
	}
	for {
		tok, err = dec.Token()
		if err != nil {
			return nil, false
		}
		if d, is := tok.(json.Delim); is {
			if d != '}' {
				return nil, false
			}
			break
		}
		key, is := tok.(string)
		if !is {
			return nil, false
		}
		dst, known := fields[key]
		if !known {
			return nil, false
		}
		if seen[key] {
			return nil, false
		}
		seen[key] = true
		if err := dec.Decode(dst); err != nil {
			return nil, false
		}
	}

	if _, err := dec.Token(); err != io.EOF {
		return nil, false
	}
	return &config.Config{
		Server:           in.Server,
		User:             in.User,
		Password:         in.Password,
		SocksPort:        in.SocksPort,
		ExtraDialTargets: in.ExtraDialTargets,
	}, true
}

func DraftJSON(draft *config.Config) ([]byte, error) {
	return json.Marshal(struct {
		Server           string   `json:"server"`
		User             string   `json:"user"`
		Password         string   `json:"password"`
		SocksPort        int      `json:"socksPort"`
		ExtraDialTargets []string `json:"extraDialTargets"`
	}{
		Server:           draft.Server,
		User:             draft.User,
		Password:         draft.Password,
		SocksPort:        draft.SocksPort,
		ExtraDialTargets: draft.ExtraDialTargets,
	})
}

func normalizeTargets(targets []string) []string {
	out := make([]string, 0, len(targets))
	for _, t := range targets {
		if t = strings.TrimSpace(t); t != "" {
			out = append(out, t)
		}
	}
	return out
}

const serverRejectedHint = " (common causes: the SOCKS port is already taken by another tunnel, the server has reverse tunnels disabled, or this account is not allowed to register the port; try again later)"

func freePort() (int, error) {
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		return 0, err
	}
	defer ln.Close()
	addr, ok := ln.Addr().(*net.TCPAddr)
	if !ok {
		return 0, i18n.Errorf("listener address is not *net.TCPAddr: %T", ln.Addr())
	}
	return addr.Port, nil
}
