package run

import (
	"bufio"
	"bytes"
	"context"
	"fmt"
	"io"
	"net"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"sync"
	"time"

	chclient "github.com/jpillora/chisel/client"
	"github.com/jpillora/chisel/share/cio"
	"github.com/billgone/kailash/tunnel-client/internal/config"
	"github.com/billgone/kailash/tunnel-client/internal/dialpolicy"
	"github.com/billgone/kailash/tunnel-client/internal/i18n"
	"github.com/billgone/kailash/tunnel-client/internal/procattr"
	"github.com/billgone/kailash/tunnel-client/internal/runstate"
	"github.com/billgone/kailash/tunnel-client/internal/svc"
)

const pollInterval = time.Second

const verifyChiselForkTimeout = 5 * time.Second

var aliveStateOf = svc.ProcessAliveState

type Prepared struct {
	Cmd string

	Args []string

	Env     []string
	LogFile *os.File
	RunID   string
}

func Prepare(ctx context.Context, l config.Layout, pid int) (*Prepared, error) {
	if err := os.MkdirAll(l.StateDir, 0700); err != nil {
		return nil, i18n.Errorf("create state dir %s: %w", l.StateDir, err)
	}
	if err := os.MkdirAll(filepath.Dir(l.LogFile), 0700); err != nil {
		return nil, i18n.Errorf("create log dir %s: %w", filepath.Dir(l.LogFile), err)
	}

	if existing, err := runstate.ReadPID(l.StateDir); err == nil {
		switch st := aliveStateOf(existing, l.CLIPath(), l.BackgroundPath(), l.ChiselPath); st {
		case svc.ProcessRunning:
			return nil, i18n.Errorf("background program already running (run.pid=%d, process state %s), refuse to start a second one", existing, st)
		case svc.ProcessUnknown:
			return nil, i18n.Errorf("run.pid=%d refers to a process that cannot be verified (process state %s: neither confirmed to be this program nor confirmed not to be); refusing to start a second instance to avoid misjudgment", existing, st)
		case svc.ProcessGone:

		}
	}
	if err := runstate.Remove(l.StateDir); err != nil {
		return nil, i18n.Errorf("clean up state files of the previous run in %s: %w", l.StateDir, err)
	}

	if err := runstate.WritePID(l.StateDir, pid); err != nil {
		return nil, i18n.Errorf("write %s: %w", runstate.PIDFile, err)
	}

	path := l.ConfigFileToRead()
	var cfg *config.Config

	lastInvalidDiag := ""
	for {
		var err error
		cfg, err = waitForConfig(ctx, path, pollInterval)
		if err != nil {
			return nil, err
		}
		if err := dialpolicy.ValidateConfig(cfg); err != nil {
			lastInvalidDiag = invalidTargetDiag(os.Stderr, lastInvalidDiag, err)

			if err := sleepCtx(ctx, pollInterval); err != nil {
				return nil, err
			}
			continue
		}
		break
	}

	if err := verifyChiselFork(l.ChiselPath); err != nil {
		return nil, err
	}

	id := runstate.NewID()
	rc := runstate.RunConfigOf(cfg.Server, cfg.SocksPort, cfg.ExtraDialTargets)
	if err := runstate.WriteRun(l.StateDir, id, rc); err != nil {
		return nil, i18n.Errorf("write run files: %w", err)
	}

	if err := rotateLogIfNeeded(l.LogFile); err != nil {
		return nil, err
	}

	logFile, err := os.OpenFile(l.LogFile, os.O_APPEND|os.O_CREATE|os.O_WRONLY, 0600)
	if err != nil {
		return nil, i18n.Errorf("open log file %s: %w", l.LogFile, err)
	}
	if err := writeMarker(logFile, id); err != nil {
		logFile.Close()
		return nil, i18n.Errorf("write run id line to %s: %w", l.LogFile, err)
	}

	return &Prepared{
		Cmd:     l.ChiselPath,
		Args:    launchArgs(cfg),
		Env:     launchEnv(cfg),
		LogFile: logFile,
		RunID:   id,
	}, nil
}

func checkChiselExecutable(path string) error {
	fi, err := os.Stat(path)
	if err != nil {
		if os.IsNotExist(err) {
			return i18n.Errorf("failed to start chisel: %s does not exist", path)
		}
		return i18n.Errorf("failed to start chisel: cannot stat %s: %w", path, err)
	}

	if err := checkExecutableForm(fi, path); err != nil {
		return err
	}
	return nil
}

func verifyChiselFork(path string) error {
	ctx, cancel := context.WithTimeout(context.Background(), verifyChiselForkTimeout)
	defer cancel()
	cmd := exec.CommandContext(ctx, path, "client", "--help")
	cmd.SysProcAttr = procattr.ProcessAttr()
	out, err := cmd.CombinedOutput()
	if err != nil {
		return i18n.Errorf("failed to start chisel: cannot execute %s: %w", path, err)
	}
	if !strings.Contains(string(out), "--dial-allow") {
		return i18n.Errorf("%s is not a chisel fork with dial allowlist support (missing --dial-allow); please install the fork build", path)
	}
	return nil
}

func dialTrackedOn(stop <-chan struct{}) func(ctx context.Context, network, addr string) (net.Conn, error) {
	return func(ctx context.Context, network, addr string) (net.Conn, error) {
		var dialer net.Dialer
		conn, err := dialer.DialContext(ctx, network, addr)
		if err != nil {
			return nil, err
		}
		tracked := &trackedConn{Conn: conn, closed: make(chan struct{})}
		go func() {
			select {
			case <-stop:
				_ = tracked.Close()
			case <-tracked.closed:
			}
		}()
		return tracked, nil
	}
}

type trackedConn struct {
	net.Conn
	once   sync.Once
	closed chan struct{}
}

func (c *trackedConn) Close() error {
	c.once.Do(func() { close(c.closed) })
	return c.Conn.Close()
}

var logSetupMu sync.Mutex

type StartError struct {
	Message string
	Cause   error
}

func (e *StartError) Error() string { return e.Message }
func (e *StartError) Unwrap() error { return e.Cause }

func newStartError(password string, cause error) *StartError {
	var buf bytes.Buffer
	logger := cio.NewLoggerFlag("client", 0)
	logger.Info = true
	logger.SetOutput(&buf)
	logger.SetRedact(password)
	logger.Infof("%v", cause)
	message := strings.TrimSuffix(strings.TrimPrefix(buf.String(), "client: "), "\n")
	return &StartError{Message: i18n.Tr("start temporary chisel") + ": " + message, Cause: cause}
}

func clientEnvKey(key string) bool {
	return strings.EqualFold(key, "AUTH") ||
		(len(key) >= len("CHISEL_") && strings.EqualFold(key[:len("CHISEL_")], "CHISEL_"))
}

func unsetClientEnv() error {
	for _, kv := range os.Environ() {
		key, _, _ := strings.Cut(kv, "=")
		if clientEnvKey(key) {
			if err := os.Unsetenv(key); err != nil {
				return i18n.Errorf("clean up environment variable %s: %w", key, err)
			}
		}
	}
	return nil
}

func StartTemporary(ctx context.Context, cfg *config.Config, socksPort int) (string, <-chan string, func(), error) {
	return startTemporaryWithResolver(ctx, cfg, socksPort, net.DefaultResolver.LookupHost)
}

func startTemporaryWithResolver(ctx context.Context, cfg *config.Config, socksPort int,
	resolve func(context.Context, string) ([]string, error)) (string, <-chan string, func(), error) {
	id := runstate.NewID()

	if err := unsetClientEnv(); err != nil {
		return "", nil, nil, err
	}

	pipeR, pipeW, err := os.Pipe()
	if err != nil {
		return "", nil, nil, i18n.Errorf("create log pipe: %w", err)
	}
	closePipes := func() {
		_ = pipeR.Close()
		_ = pipeW.Close()
	}

	stopCtx, cancel := context.WithCancel(ctx)
	logSetupMu.Lock()
	cio.SetDefaultOutput(pipeW)
	client, err := chclient.NewClient(&chclient.Config{
		Auth:          cfg.User + ":" + cfg.Password,
		KeepAlive:     25 * time.Second,
		MaxRetryCount: -1,
		Server:        cfg.Server,
		Remotes:       []string{fmt.Sprintf("R:0.0.0.0:%d:socks", socksPort)},
		DialAllow:     strings.Split(dialAllowValue(cfg), ","),

		ResolveDialTargets: func(_ context.Context, host string) ([]string, error) {
			return resolve(ctx, host)
		},
		DialContext: dialTrackedOn(stopCtx.Done()),
	})
	cio.SetDefaultOutput(os.Stderr)
	logSetupMu.Unlock()
	if err != nil {
		cancel()
		closePipes()
		return "", nil, nil, newStartError(cfg.Password, err)
	}
	if err := client.Start(stopCtx); err != nil {
		cancel()
		closePipes()
		return "", nil, nil, newStartError(cfg.Password, err)
	}

	lines := make(chan string)
	clientDone := make(chan struct{})
	done := make(chan struct{})
	stopped := make(chan struct{})
	var stopOnce sync.Once

	go func() {
		defer close(clientDone)
		_ = client.Wait()
		cancel()
		_ = pipeW.Close()
	}()
	go func() {
		defer close(lines)
		defer close(done)
		defer pipeR.Close()
		select {
		case lines <- runstate.MarkerPrefix + id:
		case <-stopped:
			return
		}
		feedLines(pipeR, lines, stopped)
	}()

	stop := func() {
		stopOnce.Do(func() {
			close(stopped)
			cancel()
		})
		<-clientDone
		<-done
	}
	return id, lines, stop, nil
}

func feedLines(r io.Reader, lines chan<- string, stopped <-chan struct{}) {
	scanner := bufio.NewScanner(r)
	for scanner.Scan() {
		select {
		case lines <- scanner.Text():
		case <-stopped:
			return
		}
	}
	if err := scanner.Err(); err != nil {
		select {
		case lines <- "client: Connection error: " + i18n.Tr("log reading interrupted (line too long or pipe error)"):
		case <-stopped:
		}
	}
}

func invalidTargetDiag(w io.Writer, last string, err error) string {
	reason := err.Error()
	if reason == last {
		return last
	}

	fmt.Fprintf(w, "[run] %s: %v\n", i18n.Tr("extra dial targets invalid, waiting for the config file to be fixed"), err)
	return reason
}

func waitForConfig(ctx context.Context, path string, every time.Duration) (*config.Config, error) {
	ticker := time.NewTicker(every)
	defer ticker.Stop()
	for {
		cfg, err := readConfigFile(path)
		if err == nil {
			return cfg, nil
		}
		select {
		case <-ctx.Done():
			return nil, ctx.Err()
		case <-ticker.C:
		}
	}
}

func readConfigFile(path string) (*config.Config, error) {
	src, err := os.ReadFile(path)
	if err != nil {
		return nil, err
	}
	cfg, err := config.Parse(src)
	if err != nil {
		return nil, i18n.Errorf("invalid config: %w", err)
	}
	return cfg, nil
}

func sleepCtx(ctx context.Context, d time.Duration) error {
	select {
	case <-ctx.Done():
		return ctx.Err()
	case <-time.After(d):
		return nil
	}
}

func launchArgs(cfg *config.Config) []string {
	return []string{
		"client",
		cfg.Server,
		fmt.Sprintf("R:0.0.0.0:%d:socks", cfg.SocksPort),
	}
}

func launchEnv(cfg *config.Config) []string {
	inherited := os.Environ()
	env := make([]string, 0, len(inherited)+2)
	for _, kv := range inherited {
		key, _, _ := strings.Cut(kv, "=")
		if key == "AUTH" || strings.HasPrefix(key, "CHISEL_") {
			continue
		}
		env = append(env, kv)
	}
	env = append(env,
		"AUTH="+cfg.User+":"+cfg.Password,
		"CHISEL_DIAL_ALLOW="+dialAllowValue(cfg),
	)
	return env
}

func dialAllowValue(cfg *config.Config) string {
	entries := make([]string, 0, 1+len(cfg.ExtraDialTargets))
	entries = append(entries, dialpolicy.DefaultEntry)
	entries = append(entries, cfg.ExtraDialTargets...)
	return strings.Join(entries, ",")
}

func writeMarker(f *os.File, id string) error {
	_, err := f.WriteString(runstate.MarkerPrefix + id + "\n")
	if err != nil {
		return fmt.Errorf("write marker: %w", err)
	}
	return nil
}
