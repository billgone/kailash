package status

import (
	"context"
	"errors"
	"fmt"
	"io"
	"log"
	"time"

	"github.com/billgone/kailash/tunnel-client/internal/config"
	"github.com/billgone/kailash/tunnel-client/internal/i18n"
	"github.com/billgone/kailash/tunnel-client/internal/svc"
)

const maxConsecutiveFailures = 10

type WatchOptions struct {
	Interval time.Duration

	Heartbeat time.Duration

	Out io.Writer

	Err io.Writer

	ClientVersion string
	ChiselVersion string

	ParentAlive func() bool
}

func Watch(ctx context.Context, l config.Layout, alive func(pid int) svc.ProcessState, opt WatchOptions) error {
	if opt.Out == nil || opt.Err == nil {
		return errors.New(i18n.Tr("status: WatchOptions Out and Err must not be nil"))
	}
	if opt.Interval <= 0 || opt.Heartbeat <= 0 {
		return i18n.Errorf("status: Interval and Heartbeat must be positive, got %s / %s", opt.Interval, opt.Heartbeat)
	}

	diag := log.New(opt.Err, "[status-watch] ", log.LstdFlags)
	diag.Printf("%s", fmt.Sprintf(i18n.Tr("watch started: interval=%s heartbeat=%s layout=%s"), opt.Interval, opt.Heartbeat, l.Name))

	var tailer *logTailer
	var tailerRunID string
	logRead := func(l config.Layout, runID string) (connection string, denied int, lastError string, err error) {
		if tailer == nil || tailerRunID != runID {
			t, err := newLogTailer(runID, l)
			if err != nil {
				return "", 0, "", err
			}
			tailer, tailerRunID = t, runID
		}
		if err := tailer.poll(); err != nil {
			return "", 0, "", err
		}
		return tailer.ls.Connection, tailer.ls.Denied, tailer.ls.LastError, nil
	}

	build := func() (Snapshot, error) {
		return assemble(l, alive, opt.ClientVersion, opt.ChiselVersion, logRead)
	}
	emit := func(s Snapshot) error {
		_, err := opt.Out.Write(s.JSON())
		return err
	}

	var (
		cur        Snapshot
		have       bool
		lastOutput time.Time
		failCount  int

		lastFailReason string
	)

	snap, err := build()
	if err != nil {
		failCount, lastFailReason = 1, err.Error()
		diag.Printf("%s", fmt.Sprintf(i18n.Tr("failed to compute status, will retry next round: %v"), err))
	} else {
		if err := emit(snap); err != nil {
			return i18n.Errorf("emit status: %w", err)
		}
		cur, have, lastOutput = snap, true, time.Now()
	}

	ticker := time.NewTicker(opt.Interval)
	defer ticker.Stop()

	for {
		select {
		case <-ctx.Done():
			return ctx.Err()
		case <-ticker.C:

			if opt.ParentAlive != nil && !opt.ParentAlive() {
				diag.Printf("%s", i18n.Tr("parent process (the launcher) has exited, watch ending"))
				return errors.New(i18n.Tr("parent process (the launcher) has exited, status --watch ends"))
			}
			snap, err := build()
			switch {
			case err != nil:
				failCount++
				if reason := err.Error(); reason != lastFailReason {
					diag.Printf("%s", fmt.Sprintf(i18n.Tr("failed to compute status (%d consecutive failures), keeping the last output and continuing: %v"), failCount, err))
					lastFailReason = reason
				}
				if failCount >= maxConsecutiveFailures {
					return i18n.Errorf("%d consecutive failures computing status: %w", failCount, err)
				}

			default:
				failCount = 0
				if !have || !sameContent(cur, snap) {
					snap.StateChangedAt = time.Now().UTC().Truncate(time.Second)
					if err := emit(snap); err != nil {
						return i18n.Errorf("emit status: %w", err)
					}
					cur, have, lastOutput = snap, true, time.Now()
				}
			}

			if have && time.Since(lastOutput) >= opt.Heartbeat {
				if err := emit(cur); err != nil {
					return i18n.Errorf("emit heartbeat: %w", err)
				}
				lastOutput = time.Now()
			}
		}
	}
}

func sameContent(a, b Snapshot) bool {
	a.StateChangedAt = time.Time{}
	b.StateChangedAt = time.Time{}
	return a == b
}
