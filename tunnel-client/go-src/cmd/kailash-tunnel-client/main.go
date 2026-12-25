package main

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"os"
	"os/exec"
	"os/signal"
	"path/filepath"
	"strings"
	"syscall"
	"time"

	checkpkg "github.com/billgone/kailash/tunnel-client/internal/check"
	"github.com/billgone/kailash/tunnel-client/internal/config"
	"github.com/billgone/kailash/tunnel-client/internal/i18n"
	"github.com/billgone/kailash/tunnel-client/internal/install"
	"github.com/billgone/kailash/tunnel-client/internal/logio"
	"github.com/billgone/kailash/tunnel-client/internal/parentmon"
	"github.com/billgone/kailash/tunnel-client/internal/procattr"
	runpkg "github.com/billgone/kailash/tunnel-client/internal/run"
	"github.com/billgone/kailash/tunnel-client/internal/status"
	"github.com/billgone/kailash/tunnel-client/internal/svc"
)

var version = "0.0.0-dev"

var (
	commit     = ""
	buildStamp = ""
)

var availableCommands = []string{
	"version", "status", "run", "check",
	"configure", "start", "stop", "restart", "autostart", "logs", "install", "uninstall",
	"prepare-upgrade",
}

func run(args []string) (string, error) {
	command := ""
	rest := []string(nil)
	if len(args) > 0 {
		command = args[0]
		rest = args[1:]
	}

	switch command {
	case "version":
		if len(rest) > 0 {
			return "", i18n.Errorf("version does not accept arguments (got %q)", rest[0])
		}

		lines := []string{version}
		if commit != "" {
			lines = append(lines, "commit="+commit)
		}
		if buildStamp != "" {
			lines = append(lines, "built="+buildStamp)
		}
		return strings.Join(lines, "\n") + "\n", nil
	case "status":
		return runStatus(rest)
	case "run":
		return runRun(rest)
	case "check":
		return runCheck(rest)
	case "configure":
		return runConfigure(rest)
	case "start":
		return runControl("start", rest, startFn)
	case "stop":
		return runControl("stop", rest, stopFn)
	case "restart":
		return runControl("restart", rest, restartFn)
	case "autostart":
		return runAutostart(rest)
	case "logs":
		return runLogs(rest)
	case "install":
		return runInstall(rest)
	case "uninstall":
		return runUninstall(rest)
	case "prepare-upgrade":
		return runPrepareUpgrade(rest)
	case "":
		return "", unknownCommandError("")
	default:
		return "", unknownCommandError(command)
	}
}

func runStatus(args []string) (string, error) {
	configDir, stateDir, chiselPath, watch, err := parseDirFlags(args,
		map[string]bool{"--json": true, "--watch": true},
		i18n.Tr("available flags are [--json] [--watch] [--config-dir <dir>] [--state-dir <dir>] [--chisel-path <path>]"))
	if err != nil {
		return "", err
	}

	layout, err := config.Detect()
	if err != nil {
		return "", err
	}
	applyDirOverrides(&layout, configDir, stateDir, chiselPath)
	chiselVer := chiselVersion(layout.ChiselPath)

	alive := func(pid int) svc.ProcessState {
		return svc.ProcessAliveState(pid, layout.CLIPath(), layout.BackgroundPath(), layout.ChiselPath)
	}

	if !watch {
		snap, err := status.Build(layout, alive, version, chiselVer)
		if err != nil {
			return "", err
		}
		return string(snap.JSON()), nil
	}

	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()
	err = status.Watch(ctx, layout, alive, status.WatchOptions{
		Interval:      time.Second,
		Heartbeat:     30 * time.Second,
		Out:           os.Stdout,
		Err:           os.Stderr,
		ClientVersion: version,
		ChiselVersion: chiselVer,
		ParentAlive:   watchParentMonitor(os.Stderr),
	})
	if errors.Is(err, context.Canceled) {
		return "", nil
	}
	return "", err
}

func watchParentMonitor(diag io.Writer) func() bool {
	if !parentmon.Requested() {
		return nil
	}
	monitor, err := parentmon.New()
	if err != nil {
		fmt.Fprintf(diag, "[status-watch] %s: %v\n", i18n.Tr("parent monitor could not start; continuing without it"), err)
		return nil
	}
	return monitor.Alive
}

func runRun(args []string) (string, error) {
	configDir, stateDir, chiselPath, _, err := parseDirFlags(args, nil,
		i18n.Tr("available flags are [--config-dir <dir>] [--state-dir <dir>] [--chisel-path <path>]"))
	if err != nil {
		return "", err
	}

	layout, err := config.Detect()
	if err != nil {
		return "", err
	}
	applyDirOverrides(&layout, configDir, stateDir, chiselPath)
	if err := redirectRunOutput(layout); err != nil {
		return "", err
	}

	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()
	prepared, err := runpkg.Prepare(ctx, layout, os.Getpid())
	if err != nil {
		if errors.Is(err, context.Canceled) {
			return "", nil
		}
		return "", err
	}
	usePreparedRunOutput(prepared.LogFile)
	if err := runpkg.Launch(prepared); err != nil {
		return "", err
	}
	return "", nil
}

func runCheck(args []string) (string, error) {
	if len(args) != 1 || args[0] != "--stdin" {
		return "", i18n.Errorf("check accepts exactly one argument --stdin (usage: check --stdin)")
	}

	input, err := io.ReadAll(os.Stdin)
	if err != nil {
		return "", i18n.Errorf("read standard input: %w", err)
	}

	input, keptErr := resolveCheckInput(input)
	if keptErr != nil {
		result := checkpkg.Result{Error: keptErr.Error()}
		out, merr := json.Marshal(result)
		if merr != nil {
			return "", merr
		}
		fmt.Println(string(out))
		os.Exit(result.ExitCode())
	}

	ctx, stop := signal.NotifyContext(context.Background(), checkSignals()...)
	defer stop()
	result, err := checkpkg.Run(ctx, input)
	if err != nil {
		if errors.Is(err, context.Canceled) {
			os.Exit(130)
		}
		return "", err
	}
	out, err := json.Marshal(result)
	if err != nil {
		return "", err
	}
	fmt.Println(string(out))
	os.Exit(result.ExitCode())
	return "", nil
}

var (
	detectFn = config.Detect

	configureFn = func(l config.Layout, newConfig []byte) svc.ConfigureResult {
		m, err := svc.New(l)
		if err != nil {
			return svc.ConfigureResult{FailStep: "control", Err: i18n.Errorf("get service manager: %w", err)}
		}
		return svc.Configure(l, m, newConfig)
	}

	startFn   = func(l config.Layout) error { return controlWithManager(l, svc.Start) }
	stopFn    = func(l config.Layout) error { return controlWithManager(l, svc.Stop) }
	restartFn = func(l config.Layout) error { return controlWithManager(l, svc.Restart) }

	autostartFn = func(l config.Layout, on bool) error {
		return controlWithManager(l, func(l config.Layout, m svc.Manager) error {
			return svc.Autostart(l, m, on)
		})
	}
	autostartQueryFn = func(l config.Layout) (bool, error) {
		m, err := svc.New(l)
		if err != nil {
			return false, err
		}
		return m.Enabled()
	}

	installFn   = installUser
	uninstallFn = uninstallUser

	prepareUpgradeFn = prepareUpgradeUser

	precheckFn = preControlCheck
)

func controlWithManager(l config.Layout, op func(config.Layout, svc.Manager) error) error {
	m, err := svc.New(l)
	if err != nil {
		return i18n.Errorf("get service manager: %w", err)
	}
	return op(l, m)
}

func runConfigure(args []string) (string, error) {
	if len(args) != 1 || args[0] != "--stdin" {
		return "", i18n.Errorf("configure accepts exactly one argument --stdin (usage: configure --stdin)")
	}
	layout, err := detectFn()
	if err != nil {
		return "", err
	}
	input, err := io.ReadAll(os.Stdin)
	if err != nil {
		return "", i18n.Errorf("read standard input: %w", err)
	}
	out, exitCode, err := configureRun(layout, input)
	if err != nil {
		return "", err
	}

	fmt.Print(out)
	if exitCode != 0 {
		os.Exit(exitCode)
	}
	return "", nil
}

func keptPassword(l config.Layout) (string, error) {
	data, err := os.ReadFile(l.ConfigFileToRead())
	if err != nil {
		if errors.Is(err, os.ErrNotExist) {
			return "", nil
		}
		return "", i18n.Errorf("read saved config: %w", err)
	}
	saved, perr := config.Parse(data)
	if saved != nil && saved.Password != "" {
		return saved.Password, nil
	}
	if perr != nil {
		return "", i18n.Errorf("read saved password: %w", perr)
	}
	return "", nil
}

func resolveCheckInput(input []byte) ([]byte, error) {
	draft, ok := checkpkg.StdinJSON(input)
	if !ok || draft.Password != "" {
		return input, nil
	}
	layout, err := detectFn()
	if err != nil {
		return nil, err
	}
	kept, err := keptPassword(layout)
	if err != nil {
		return nil, err
	}
	draft.Password = kept
	reencoded, err := checkpkg.DraftJSON(draft)
	if err != nil {
		return nil, i18n.Errorf("re-encode draft: %w", err)
	}
	return reencoded, nil
}

func configureRun(l config.Layout, input []byte) (string, int, error) {
	draft, ok := checkpkg.StdinJSON(input)
	if !ok {
		res := svc.ConfigureResult{FailStep: "validate", Err: errors.New(i18n.Tr("invalid input JSON"))}
		return configureResultJSON(res)
	}

	if draft.Password == "" {
		kept, err := keptPassword(l)
		if err != nil {
			return configureResultJSON(svc.ConfigureResult{FailStep: "validate", Err: err})
		}
		draft.Password = kept
	}
	if err := checkpkg.ValidateDraft(draft); err != nil {
		return configureResultJSON(svc.ConfigureResult{FailStep: "validate", Err: err})
	}
	return configureResultJSON(configureFn(l, config.Render(draft)))
}

func configureResultJSON(res svc.ConfigureResult) (string, int, error) {
	out := struct {
		ConfigSaved bool   `json:"configSaved"`
		Restarted   bool   `json:"restarted"`
		FailStep    string `json:"failStep"`
		Error       string `json:"error"`
	}{
		ConfigSaved: res.ConfigSaved,
		Restarted:   res.Restarted,
		FailStep:    res.FailStep,
	}
	if res.Err != nil {
		out.Error = res.Err.Error()
	}
	b, err := json.Marshal(out)
	if err != nil {
		return "", 0, err
	}
	return string(b) + "\n", res.ExitCode(), nil
}

func runControl(name string, args []string, op func(config.Layout) error) (string, error) {
	if len(args) > 0 {
		return "", i18n.Errorf("%s does not accept arguments (got %q)", name, args[0])
	}
	layout, err := detectFn()
	if err != nil {
		return "", err
	}
	return "", op(layout)
}

func runAutostart(args []string) (string, error) {
	layout, err := detectFn()
	if err != nil {
		return "", err
	}
	out, exitCode, err := autostartRun(layout, args)
	if err != nil {
		return "", err
	}
	if exitCode != 0 {
		fmt.Print(out)
		os.Exit(exitCode)
	}
	return out, nil
}

func autostartRun(l config.Layout, args []string) (string, int, error) {
	switch len(args) {
	case 0:

		on, err := autostartQueryFn(l)
		if err != nil {
			return "", 0, err
		}
		if on {
			return "on\n", 0, nil
		}
		return "off\n", 0, nil
	case 1:
		var on bool
		switch args[0] {
		case "on":
			on = true
		case "off":
			on = false
		default:
			return "", 0, i18n.Errorf("unknown autostart argument %q: expected on, off, or no argument to query", args[0])
		}
		return "", 0, autostartFn(l, on)
	default:
		return "", 0, i18n.Errorf("autostart accepts at most one argument (got %d)", len(args))
	}
}

func runLogs(args []string) (string, error) {
	if len(args) > 0 {
		return "", i18n.Errorf("logs does not accept arguments (got %q)", args[0])
	}
	layout, err := detectFn()
	if err != nil {
		return "", err
	}
	data, err := logio.ReadFile(layout.LogFile)
	if err != nil {
		if os.IsNotExist(err) {
			return "", i18n.Errorf("no logs yet: %s does not exist — the background program has not run yet (run configure first to save the config; the service manager starts it after install)", layout.LogFile)
		}
		return "", i18n.Errorf("read log file %s: %w", layout.LogFile, err)
	}
	return tailLines(string(data), logTailLines), nil
}

const logTailLines = 200

func tailLines(text string, n int) string {
	lines := strings.Split(text, "\n")
	if len(lines) > 0 && lines[len(lines)-1] == "" {
		lines = lines[:len(lines)-1]
	}
	if len(lines) > n {
		lines = lines[len(lines)-n:]
	}
	if len(lines) == 0 {
		return ""
	}
	return strings.Join(lines, "\n") + "\n"
}

func runInstall(args []string) (string, error) {
	opt, err := parseInstallFlags(args)
	if err != nil {
		return "", err
	}
	layout, err := detectFn()
	if err != nil {
		return "", err
	}
	if err := precheckFn(layout); err != nil {
		return "", err
	}
	if err := preInstallCheck(layout); err != nil {
		return "", err
	}
	dockerMigrationWarnFn()
	release, err := svc.Acquire(layout.LockFile, svc.ControlLockWait)
	if err != nil {
		return "", err
	}
	defer release()
	return "", installFn(layout, opt)
}

func runUninstall(args []string) (string, error) {
	opt, err := parseUninstallFlags(args)
	if err != nil {
		return "", err
	}
	layout, err := detectFn()
	if err != nil {
		return "", err
	}
	if err := precheckFn(layout); err != nil {
		return "", err
	}
	release, err := svc.Acquire(layout.LockFile, svc.ControlLockWait)
	if err != nil {
		return "", err
	}
	uerr := uninstallFn(layout, opt)
	release()
	if uerr == nil && opt.Purge {
		_ = os.Remove(layout.LockFile)
		_ = os.Remove(filepath.Dir(layout.LockFile))
	}
	return "", uerr
}

func runPrepareUpgrade(args []string) (string, error) {
	if len(args) > 0 {
		return "", i18n.Errorf("prepare-upgrade does not accept arguments (got %q)", args[0])
	}
	layout, err := detectFn()
	if err != nil {
		return "", err
	}
	release, err := svc.Acquire(layout.LockFile, svc.ControlLockWait)
	if err != nil {
		return "", err
	}
	defer release()
	return "", prepareUpgradeFn(layout)
}

func parseInstallFlags(args []string) (install.Options, error) {
	usage := "available flags are [--user] [--linger]"
	var opt install.Options
	for _, arg := range args {
		switch arg {
		case "--user":

		case "--linger":
			opt.Linger = true
		case "--system":
			return install.Options{}, errors.New("--system is not supported: system-level installation is handled by the .deb package; the install command only provides user-level installation")
		default:
			return install.Options{}, fmt.Errorf("unknown flag %q: %s", arg, usage)
		}
	}
	return opt, nil
}

func parseUninstallFlags(args []string) (install.Options, error) {
	usage := "available flags are [--purge]"
	var opt install.Options
	for _, arg := range args {
		switch arg {
		case "--purge":
			opt.Purge = true
		default:
			return install.Options{}, fmt.Errorf("unknown flag %q: %s", arg, usage)
		}
	}
	return opt, nil
}

func parseDirFlags(args []string, boolFlags map[string]bool, usage string) (configDir, stateDir, chiselPath string, watch bool, err error) {
	watch = false
	i := 0
	for i < len(args) {
		arg := args[i]
		switch arg {
		case "--config-dir":
			if i+1 >= len(args) {
				return "", "", "", false, i18n.Errorf("--config-dir requires a directory argument")
			}
			i++
			configDir = args[i]
		case "--state-dir":
			if i+1 >= len(args) {
				return "", "", "", false, i18n.Errorf("--state-dir requires a directory argument")
			}
			i++
			stateDir = args[i]
		case "--chisel-path":
			if i+1 >= len(args) {
				return "", "", "", false, i18n.Errorf("--chisel-path requires a path argument")
			}
			i++
			chiselPath = args[i]
		default:
			if !boolFlags[arg] {
				return "", "", "", false, i18n.Errorf("unknown flag %q: %s", arg, usage)
			}
			if arg == "--watch" {
				watch = true
			}
		}
		i++
	}
	return configDir, stateDir, chiselPath, watch, nil
}

func applyDirOverrides(layout *config.Layout, configDir, stateDir, chiselPath string) {
	if configDir != "" {
		layout.ConfigFile = filepath.Join(configDir, config.FileName)
	}
	if stateDir != "" {
		layout.StateDir = stateDir
		layout.LogFile = filepath.Join(stateDir, "client.log")
		if !layout.System {
			layout.LockFile = filepath.Join(stateDir, "control.lock")
		}
	}
	if chiselPath != "" {
		layout.ChiselPath = chiselPath
	}
}

func chiselVersion(path string) string {
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	cmd := exec.CommandContext(ctx, path, "--version")
	cmd.SysProcAttr = procattr.ProcessAttr()
	out, err := cmd.Output()
	if err != nil {
		return ""
	}
	fields := strings.Fields(string(out))
	if len(fields) == 0 {
		return ""
	}
	return fields[0]
}

func unknownCommandError(command string) error {
	if command == "" {
		return i18n.Errorf("unknown command: expected one of [%s], got no command",
			strings.Join(availableCommands, ", "))
	}
	return i18n.Errorf("unknown command %q: available commands are [%s]",
		command, strings.Join(availableCommands, ", "))
}

func main() {
	output, err := run(os.Args[1:])
	if err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(1)
	}
	fmt.Print(output)
}
