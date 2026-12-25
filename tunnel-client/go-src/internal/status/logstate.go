package status

import (
	"strings"

	"github.com/billgone/kailash/tunnel-client/internal/i18n"
)

const (
	ConnUnconfigured = "unconfigured"

	ConnStarting = "starting"

	ConnConnected = "connected"

	ConnDisconnected = "disconnected"

	ConnUnknown = "unknown"
)

const (
	fixedAuthFailed     = "authentication failed"
	fixedServerRejected = "server rejected the client configuration"
	fixedGiveUp         = "gave up retrying"
)

const ServerRejectedText = fixedServerRejected

const clientLogPrefix = "client: "

const attemptSuffixMark = " (Attempt: "

const (
	msgConnError       = "Connection error: "
	msgAuthFailed      = "Authentication failed"
	msgCfgVerifyFailed = "Config verification failed"
	msgGiveUp          = "Give up"
	msgConnected       = "Connected (Latency "
	msgConnecting      = "Connecting to "
	msgDisconnected    = "Disconnected"
	msgDenied          = "[dial-policy] denied "
	msgRetrying        = "Retrying in "
	msgCancelled       = "Cancelled"

	msgServerRejected = "server rejected client config"
)

type LogState struct {
	Connection string

	Denied int

	LastError string

	marker string

	started bool

	fixedError bool
}

func NewLogState(marker string) *LogState {
	return &LogState{
		Connection: ConnUnknown,
		marker:     marker,
	}
}

func (s *LogState) Started() bool {
	return s.started
}

func (s *LogState) Feed(line string) bool {
	prevConn, prevDenied, prevErr := s.Connection, s.Denied, s.LastError
	s.apply(line)
	return s.Connection != prevConn || s.Denied != prevDenied || s.LastError != prevErr
}

func (s *LogState) apply(line string) {
	if !s.started {
		if !strings.Contains(line, s.marker) {
			return
		}

		s.started = true
		s.Connection = ConnStarting
		return
	}

	if strings.Contains(line, s.marker) {
		return
	}

	idx := strings.Index(line, clientLogPrefix)
	if idx < 0 {
		return
	}
	msg := line[idx+len(clientLogPrefix):]

	switch {
	case strings.HasPrefix(msg, msgConnError):
		s.onConnError(msg[len(msgConnError):])

	case strings.HasPrefix(msg, msgAuthFailed):
		s.disconnectFixed(i18n.Tr(fixedAuthFailed))
	case strings.HasPrefix(msg, msgCfgVerifyFailed):
		s.disconnectFixed(i18n.Tr(fixedServerRejected))
	case strings.HasPrefix(msg, msgGiveUp):
		s.disconnectFixed(i18n.Tr(fixedGiveUp))

	case strings.HasPrefix(msg, msgConnected):
		s.Connection = ConnConnected
		s.clearError()
	case strings.HasPrefix(msg, msgConnecting):
		s.Connection = ConnStarting
		s.clearError()
	case strings.HasPrefix(msg, msgDisconnected):
		s.Connection = ConnDisconnected
		s.clearError()

	case strings.HasPrefix(msg, msgDenied):
		s.Denied++

	case strings.HasPrefix(msg, msgRetrying):
		s.fixedError = false

	case strings.HasPrefix(msg, msgCancelled):

	}

}

func (s *LogState) onConnError(reason string) {
	if i := strings.Index(reason, attemptSuffixMark); i >= 0 {
		reason = reason[:i]
	}
	if strings.Contains(reason, msgServerRejected) {
		s.Connection = ConnDisconnected
		s.LastError = i18n.Tr(fixedServerRejected)
		s.fixedError = true
		return
	}
	if s.fixedError {
		s.Connection = ConnDisconnected
		return
	}

	s.Connection = ConnDisconnected
	s.LastError = reason
}

func (s *LogState) disconnectFixed(text string) {
	s.Connection = ConnDisconnected
	s.LastError = text
	s.fixedError = true
}

func (s *LogState) clearError() {
	s.LastError = ""
	s.fixedError = false
}
