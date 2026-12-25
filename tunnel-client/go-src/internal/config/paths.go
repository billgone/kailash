package config

import (
	"errors"
	"os"
	"path/filepath"
	"runtime"

	"github.com/billgone/kailash/tunnel-client/internal/i18n"
)

type Layout struct {
	Name       string
	System     bool
	Home       string
	BinDir     string
	ChiselPath string
	StateDir   string
	LockFile   string
	ConfigFile string
	LogFile    string
}

func LinuxUser(home string) Layout {
	stateDir := filepath.Join(home, ".local", "state", "kailash-tunnel-client")
	return Layout{
		Name:       "linux-user",
		System:     false,
		Home:       home,
		BinDir:     filepath.Join(home, ".local", "bin"),
		ChiselPath: filepath.Join(home, ".local", "share", "kailash-tunnel-client", "chisel"),
		StateDir:   stateDir,
		LockFile:   filepath.Join(stateDir, lockFileName),
		ConfigFile: filepath.Join(home, ".config", "kailash-tunnel-client", "client.env"),
		LogFile:    filepath.Join(stateDir, "client.log"),
	}
}

func LinuxSystem() Layout {
	binDir := "/usr/lib/kailash-tunnel-client"
	return Layout{
		Name:       "linux-system",
		System:     true,
		BinDir:     binDir,
		ChiselPath: filepath.Join(binDir, "chisel"),
		StateDir:   "/run/kailash-tunnel-client",
		LockFile:   "/var/lib/kailash-tunnel-client/control.lock",
		ConfigFile: "/etc/credstore/kailash-tunnel-client.env",
		LogFile:    "/var/log/kailash-tunnel-client/client.log",
	}
}

func MacOSUser(home string) Layout {
	binDir := filepath.Join(home, "Applications", "Kailash Tunnel Client.app", "Contents", "MacOS")
	stateDir := filepath.Join(home, "Library", "Application Support", "Kailash Tunnel Client")
	return Layout{
		Name:       "macos-user",
		System:     false,
		Home:       home,
		BinDir:     binDir,
		ChiselPath: filepath.Join(binDir, "chisel"),
		StateDir:   stateDir,
		LockFile:   filepath.Join(stateDir, lockFileName),
		ConfigFile: filepath.Join(stateDir, "client.env"),
		LogFile:    filepath.Join(home, "Library", "Logs", "kailash-tunnel-client", "client.log"),
	}
}

func WindowsUser(localAppData string) Layout {
	binDir := filepath.Join(localAppData, "Programs", "Kailash Tunnel Client")
	stateDir := filepath.Join(localAppData, "Kailash Tunnel Client")
	return Layout{
		Name:       "windows-user",
		System:     false,
		BinDir:     binDir,
		ChiselPath: filepath.Join(binDir, "chisel.exe"),
		StateDir:   stateDir,
		LockFile:   filepath.Join(stateDir, lockFileName),
		ConfigFile: filepath.Join(stateDir, "client.env"),
		LogFile:    filepath.Join(stateDir, "client.log"),
	}
}

const CLIBinName = "kailash-tunnel-client"

const backgroundBinName = CLIBinName + "w"

const lockFileName = "control.lock"

func (l Layout) CLIPath() string {
	name := CLIBinName
	if runtime.GOOS == "windows" {
		name += ".exe"
	}
	return filepath.Join(l.BinDir, name)
}

func (l Layout) BackgroundPath() string {
	if runtime.GOOS != "windows" {
		return l.CLIPath()
	}
	return filepath.Join(l.BinDir, backgroundBinName+".exe")
}

var SystemUnitPath = "/usr/lib/systemd/system/kailash-tunnel-client.service"

const credentialsEnvName = "kailash-tunnel-client.env"

const credentialsDirEnv = "CREDENTIALS_DIRECTORY"

func (l Layout) ConfigFileToRead() string {
	if l.System {
		if dir := os.Getenv(credentialsDirEnv); dir != "" {
			return filepath.Join(dir, credentialsEnvName)
		}
	}
	return l.ConfigFile
}

func Detect() (Layout, error) {
	switch runtime.GOOS {
	case "linux":
		_, err := os.Stat(SystemUnitPath)
		if err == nil {
			return LinuxSystem(), nil
		}

		if !errors.Is(err, os.ErrNotExist) {
			return Layout{}, i18n.Errorf("detecting the installation layout: cannot determine whether the unit file %s exists: %w", SystemUnitPath, err)
		}
		home, err := os.UserHomeDir()
		if err != nil {
			return Layout{}, i18n.Errorf("detecting the installation layout: cannot get the user home directory: %w", err)
		}
		return LinuxUser(home), nil
	case "darwin":
		home, err := os.UserHomeDir()
		if err != nil {
			return Layout{}, i18n.Errorf("detecting the installation layout: cannot get the user home directory: %w", err)
		}
		return MacOSUser(home), nil
	case "windows":

		localAppData, err := os.UserCacheDir()
		if err != nil {
			return Layout{}, i18n.Errorf("detecting the installation layout: cannot get the LOCALAPPDATA directory: %w", err)
		}
		return WindowsUser(localAppData), nil
	default:
		return Layout{}, i18n.Errorf("platform %s is not supported (supported: linux, darwin, windows)", runtime.GOOS)
	}
}
