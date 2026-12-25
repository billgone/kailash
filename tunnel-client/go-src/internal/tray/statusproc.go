package tray

import (
	"bufio"
	"bytes"
	"context"
	"errors"
	"io"
	"os"
	"os/exec"
	"strings"
	"sync"
	"time"

	"github.com/billgone/kailash/tunnel-client/internal/i18n"
	"github.com/billgone/kailash/tunnel-client/internal/parentmon"
)

const (
	maxStatusLineBytes = 64 << 10
	stderrTailBytes    = 64 << 10
	stderrTailLines    = 20
)

type Watcher interface {
	Start() (out io.Reader, wait func() error, stop func(), err error)
}

type AvailabilityEvent struct {
	Available bool
	Err       error
}

type Backoff struct {
	Initial time.Duration
	Max     time.Duration
	Reset   int
}

func (b Backoff) withDefaults() Backoff {
	if b.Initial <= 0 {
		b.Initial = time.Second
	}
	if b.Max <= 0 {
		b.Max = time.Minute
	}
	if b.Max < b.Initial {
		b.Max = b.Initial
	}
	if b.Reset <= 0 {
		b.Reset = 3
	}
	return b
}

func (b Backoff) next(current time.Duration) time.Duration {
	if current >= b.Max {
		return b.Max
	}
	if current > b.Max/2 {
		return b.Max
	}
	return current * 2
}

type SourceEventKind uint8

const (
	SourceEventStatus SourceEventKind = iota
	SourceEventAvailability
	SourceEventCLITooNew
)

type SourceEvent struct {
	Kind         SourceEventKind
	Status       Status
	Availability AvailabilityEvent
	Err          error
}

type StatusSource struct {
	Events  <-chan SourceEvent
	watcher Watcher
	backoff Backoff
	wait    func(context.Context, time.Duration) bool
	events  chan SourceEvent
	startWG sync.WaitGroup
}

func NewStatusSource(watcher Watcher, backoff Backoff) *StatusSource {
	s := &StatusSource{
		watcher: watcher,
		backoff: backoff.withDefaults(),
		wait:    waitForBackoff,
		events:  make(chan SourceEvent, 16),
	}
	s.Events = s.events
	return s
}

type statusSourceState struct {
	delay           time.Duration
	available       bool
	availabilitySet bool
	availabilityErr string
	legalStreak     int
}

func (s *StatusSource) Run(ctx context.Context) {
	defer close(s.events)

	defer s.startWG.Wait()

	state := statusSourceState{delay: s.backoff.Initial}
	for ctx.Err() == nil {
		if !s.runOnce(ctx, &state) {
			return
		}
		if !s.wait(ctx, state.delay) {
			return
		}
		state.delay = s.backoff.next(state.delay)
	}
}

type watcherResult struct {
	out  io.Reader
	wait func() error
	stop func()
	err  error
}

func (s *StatusSource) startWatcher(ctx context.Context) (watcherResult, bool) {
	if s.watcher == nil {
		return watcherResult{err: i18n.Errorf("no status Watcher configured")}, true
	}

	results := make(chan watcherResult)
	abandoned := make(chan struct{})
	s.startWG.Add(1)
	go func() {
		defer s.startWG.Done()
		out, wait, stop, err := s.watcher.Start()
		result := watcherResult{out: out, wait: wait, stop: stop, err: err}
		select {
		case results <- result:

		case <-abandoned:
			cleanupWatcherResult(result)
		}
	}()

	select {
	case result := <-results:
		return result, true
	case <-ctx.Done():
		close(abandoned)
		return watcherResult{}, false
	}
}

func cleanupWatcherResult(result watcherResult) {
	if result.stop != nil {
		result.stop()
	}
	if result.wait != nil {
		_ = result.wait()
	}
}

func (s *StatusSource) runOnce(ctx context.Context, state *statusSourceState) bool {
	result, started := s.startWatcher(ctx)
	if !started {
		return false
	}
	out, wait, stop, err := result.out, result.wait, result.stop, result.err
	if err != nil {
		cleanupWatcherResult(result)
		return s.notifyAvailability(ctx, state, false, err)
	}
	if out == nil || wait == nil || stop == nil {
		cleanupWatcherResult(result)
		err = i18n.Errorf("the status Watcher returned an incomplete reader, wait or stop")
		return s.notifyAvailability(ctx, state, false, err)
	}

	var stopOnce sync.Once
	doStop := func() { stopOnce.Do(stop) }
	stopAfterCancel := context.AfterFunc(ctx, doStop)

	reader := newLimitedLineReader(out)
	var readErr error
	for {
		line, tooLong, err := readLimitedLine(reader, maxStatusLineBytes)
		keepReading, lineErr := s.consumeLine(ctx, line, tooLong, state)
		if !keepReading {
			doStop()
			waitErr := wait()
			stopAfterCancel()
			if ctx.Err() != nil {
				return false
			}
			if lineErr != nil {
				waitErr = errors.Join(lineErr, waitErr)
			}
			return s.notifyAvailability(ctx, state, false, waitErr)
		}
		if err != nil {
			readErr = err
			break
		}
	}

	if readErr != nil && !errors.Is(readErr, io.EOF) {
		doStop()
	}
	waitErr := wait()
	stopAfterCancel()
	if ctx.Err() != nil {
		doStop()
		return false
	}
	if readErr != nil && !errors.Is(readErr, io.EOF) {
		waitErr = errors.Join(waitErr, i18n.Errorf("read status child output: %w", readErr))
	}
	return s.notifyAvailability(ctx, state, false, waitErr)
}

func (s *StatusSource) consumeLine(ctx context.Context, line []byte, tooLong bool, state *statusSourceState) (bool, error) {
	if tooLong {
		state.legalStreak = 0
		return false, i18n.Errorf("status output line exceeded 64KB and was discarded")
	}
	line = bytes.TrimSpace(line)
	if len(line) == 0 {
		return true, nil
	}

	status, err := ParseStatus(line)
	if err != nil {
		state.legalStreak = 0
		if errors.Is(err, ErrCLITooNew) {
			if !s.emit(ctx, SourceEvent{Kind: SourceEventCLITooNew, Err: ErrCLITooNew}) {
				return false, ctx.Err()
			}
		}
		return false, err
	}

	state.legalStreak++
	if !s.emit(ctx, SourceEvent{Kind: SourceEventStatus, Status: status}) {
		return false, ctx.Err()
	}
	if !s.notifyAvailability(ctx, state, true, nil) {
		return false, ctx.Err()
	}
	if state.legalStreak >= s.backoff.Reset {
		state.delay = s.backoff.Initial
		state.legalStreak = 0
	}
	return true, nil
}

func (s *StatusSource) notifyAvailability(ctx context.Context, state *statusSourceState, available bool, err error) bool {
	errText := ""
	if err != nil {
		errText = err.Error()
	}

	if state.availabilitySet && state.available == available && (available || state.availabilityErr == errText) {
		return true
	}
	event := AvailabilityEvent{Available: available, Err: err}
	if !s.emit(ctx, SourceEvent{Kind: SourceEventAvailability, Availability: event}) {
		return false
	}
	state.available = available
	state.availabilitySet = true
	state.availabilityErr = errText
	return true
}

func (s *StatusSource) emit(ctx context.Context, event SourceEvent) bool {
	select {
	case s.events <- event:
		return true
	case <-ctx.Done():
		return false
	}
}

func waitForBackoff(ctx context.Context, delay time.Duration) bool {
	timer := time.NewTimer(delay)
	defer timer.Stop()
	select {
	case <-ctx.Done():
		return false
	case <-timer.C:
		return true
	}
}

func newLimitedLineReader(reader io.Reader) *bufio.Reader {
	return bufio.NewReaderSize(reader, maxStatusLineBytes+1)
}

func readLimitedLine(reader *bufio.Reader, limit int) (line []byte, tooLong bool, err error) {
	line = make([]byte, 0, min(limit, 4096))
	for {
		fragment, readErr := reader.ReadSlice('\n')
		contentLen := len(fragment)
		if contentLen > 0 && fragment[contentLen-1] == '\n' {
			contentLen--
		}
		if !tooLong {
			if len(line)+contentLen > limit {
				tooLong = true
				line = nil
			} else {
				line = append(line, fragment[:contentLen]...)
			}
		}
		if readErr == bufio.ErrBufferFull {
			continue
		}
		return line, tooLong, readErr
	}
}

type ProcessWatcher struct {
	CLIPath string
	command func(path string, args []string, stdin []byte) *exec.Cmd
}

func NewProcessWatcher() (*ProcessWatcher, error) {
	path, err := FindCLI()
	if err != nil {
		return nil, err
	}
	return &ProcessWatcher{CLIPath: path}, nil
}

func (w *ProcessWatcher) Start() (io.Reader, func() error, func(), error) {
	command := w.command
	if command == nil {
		command = newCommand
	}
	cmd := command(w.CLIPath, []string{"status", "--watch", "--json"}, nil)

	if cmd.Env == nil {
		cmd.Env = os.Environ()
	}
	cmd.Env = append(cmd.Env, parentmon.EnvSwitch+"=1")
	stdout, err := cmd.StdoutPipe()
	if err != nil {
		return nil, nil, nil, i18n.Errorf("pipe status child stdout: %w", err)
	}
	tail := &stderrTail{}
	cmd.Stderr = tail
	if err := cmd.Start(); err != nil {
		_ = stdout.Close()
		return nil, nil, nil, i18n.Errorf("start status --watch: %w", err)
	}

	var waitOnce sync.Once
	var waitErr error
	wait := func() error {
		waitOnce.Do(func() {
			waitErr = cmd.Wait()
			if waitErr == nil {
				return
			}
			if detail := tail.String(); detail != "" {
				waitErr = i18n.Errorf("status child exited: %w; stderr tail:\n%s", waitErr, detail)
			} else {
				waitErr = i18n.Errorf("status child exited: %w", waitErr)
			}
		})
		return waitErr
	}

	var stopOnce sync.Once
	stop := func() {
		stopOnce.Do(func() {
			if cmd.Process != nil {
				_ = cmd.Process.Kill()
			}
		})
	}
	return stdout, wait, stop, nil
}

type stderrTail struct {
	data []byte
}

func (t *stderrTail) Write(data []byte) (int, error) {
	written := len(data)
	if len(data) >= stderrTailBytes {
		t.data = append(t.data[:0], data[len(data)-stderrTailBytes:]...)
		return written, nil
	}
	if overflow := len(t.data) + len(data) - stderrTailBytes; overflow > 0 {
		copy(t.data, t.data[overflow:])
		t.data = t.data[:len(t.data)-overflow]
	}
	t.data = append(t.data, data...)
	return written, nil
}

func (t *stderrTail) String() string {
	text := strings.TrimSpace(string(t.data))
	if text == "" {
		return ""
	}
	lines := strings.Split(text, "\n")
	if len(lines) > stderrTailLines {
		lines = lines[len(lines)-stderrTailLines:]
	}
	return strings.Join(lines, "\n")
}
