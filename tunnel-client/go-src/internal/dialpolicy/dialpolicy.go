package dialpolicy

import (
	"context"
	"net/netip"
	"strings"

	chiseldialpolicy "github.com/jpillora/chisel/share/dialpolicy"

	"github.com/billgone/kailash/tunnel-client/internal/config"
	"github.com/billgone/kailash/tunnel-client/internal/i18n"
)

const DefaultEntry = "loopback"

const errPrefix = config.KeyExtraDialTargets + ": "

const placeholderServerHost = "127.0.0.1"

const placeholderServerAddr = "203.0.113.1"

type nopLogger struct{}

func (nopLogger) Infof(string, ...any)  {}
func (nopLogger) Debugf(string, ...any) {}

func ValidateEntries(entries []string) error {
	if err := validateByFork(entries); err != nil {
		if num, reason, ok := locateBadEntry(entries); ok {
			if reason == "" {
				reason = i18n.Tr("the entry is invalid")
			}
			return i18n.Errorf("%sentry %d is invalid: %s", errPrefix, num, reason)
		}

		return i18n.Errorf("%sone or more entries are invalid", errPrefix)
	}
	return nil
}

func validateByFork(entries []string) error {
	_, err := chiseldialpolicy.New(
		entries,
		placeholderServerHost,
		nopLogger{},
		func(context.Context, string) ([]string, error) {
			return []string{placeholderServerAddr}, nil
		},
		func() ([]netip.Addr, error) {
			return nil, nil
		},
	)
	return err
}

func locateBadEntry(entries []string) (num int, reason string, ok bool) {
	n := 0
	for i, raw := range entries {
		s := strings.TrimSpace(raw)
		if s == "" || (i == 0 && s == DefaultEntry) {
			continue
		}
		n++
		if err := validateByFork([]string{raw}); err != nil {
			return n, entryReason(err), true
		}
	}
	return 0, "", false
}

func entryReason(err error) string {
	msg := err.Error()
	i := strings.LastIndex(msg, `": `)
	if i < 0 {
		return ""
	}
	return withoutQuotedSpans(msg[i+len(`": `):])
}

func withoutQuotedSpans(s string) string {
	parts := strings.Split(s, `"`)
	kept := make([]string, 0, len(parts))
	for i, p := range parts {
		if i%2 == 0 {
			kept = append(kept, p)
		}
	}
	return strings.TrimSpace(strings.Join(kept, " "))
}

func ValidateConfig(cfg *config.Config) error {
	entries := make([]string, 0, 1+len(cfg.ExtraDialTargets))
	entries = append(entries, DefaultEntry)
	entries = append(entries, cfg.ExtraDialTargets...)
	return ValidateEntries(entries)
}
