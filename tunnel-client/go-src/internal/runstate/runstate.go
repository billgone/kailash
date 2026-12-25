package runstate

import (
	"crypto/rand"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io/fs"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"time"

	"github.com/billgone/kailash/tunnel-client/internal/i18n"
)

const (
	PIDFile    = "run.pid"
	IDFile     = "run.id"
	ConfigFile = "run.config"
)

var (
	ErrNoPID    = errors.New("run.pid not found")
	ErrNoRun    = errors.New("run.id not found")
	ErrNoConfig = errors.New("run.config not found")
)

const MarkerPrefix = "[run] id="

type RunConfig struct {
	Server           string   `json:"server"`
	SocksPort        int      `json:"socksPort"`
	ExtraDialTargets []string `json:"extraDialTargets"`
}

func NewID() string {
	var suffix [4]byte

	if _, err := rand.Read(suffix[:]); err != nil {
		panic("runstate: crypto/rand unavailable: " + err.Error())
	}
	return fmt.Sprintf("%d-%s", time.Now().UnixNano(), hex.EncodeToString(suffix[:]))
}

func RunConfigOf(server string, socksPort int, extraDialTargets []string) RunConfig {
	targets := make([]string, len(extraDialTargets))
	copy(targets, extraDialTargets)
	return RunConfig{
		Server:           server,
		SocksPort:        socksPort,
		ExtraDialTargets: targets,
	}
}

func WritePID(dir string, pid int) error {
	return writeFileAtomic(filepath.Join(dir, PIDFile), []byte(strconv.Itoa(pid)+"\n"))
}

func WriteRun(dir, id string, rc RunConfig) error {
	configJSON, err := json.Marshal(rc)
	if err != nil {
		return fmt.Errorf("marshal run config: %w", err)
	}
	if err := writeFileAtomic(filepath.Join(dir, ConfigFile), append(configJSON, '\n')); err != nil {
		return err
	}
	return writeFileAtomic(filepath.Join(dir, IDFile), []byte(id+"\n"))
}

func ReadPID(dir string) (int, error) {
	data, err := os.ReadFile(filepath.Join(dir, PIDFile))
	if err != nil {
		if errors.Is(err, fs.ErrNotExist) {
			return 0, ErrNoPID
		}
		return 0, err
	}
	pid, err := strconv.Atoi(strings.TrimSpace(string(data)))
	if err != nil {
		return 0, fmt.Errorf("parse %s: content is not a decimal pid: %w", PIDFile, err)
	}
	if pid < 1 {
		return 0, i18n.Errorf("parse %s: content is not a valid pid: %d", PIDFile, pid)
	}
	return pid, nil
}

func ReadID(dir string) (string, error) {
	data, err := os.ReadFile(filepath.Join(dir, IDFile))
	if err != nil {
		if errors.Is(err, fs.ErrNotExist) {
			return "", ErrNoRun
		}
		return "", err
	}
	id := strings.TrimSpace(string(data))
	if id == "" {
		return "", fmt.Errorf("parse %s: file is empty", IDFile)
	}
	return id, nil
}

func ReadRunConfig(dir string) (RunConfig, error) {
	data, err := os.ReadFile(filepath.Join(dir, ConfigFile))
	if err != nil {
		if errors.Is(err, fs.ErrNotExist) {
			return RunConfig{}, ErrNoConfig
		}
		return RunConfig{}, err
	}
	var rc RunConfig
	if err := json.Unmarshal(data, &rc); err != nil {
		return RunConfig{}, fmt.Errorf("parse %s: invalid JSON: %w", ConfigFile, err)
	}
	return rc, nil
}

func Remove(dir string) error {
	for _, name := range []string{PIDFile, IDFile, ConfigFile} {
		if err := os.Remove(filepath.Join(dir, name)); err != nil && !errors.Is(err, fs.ErrNotExist) {
			return err
		}
	}
	return nil
}

func writeFileAtomic(path string, data []byte) error {
	f, err := os.CreateTemp(filepath.Dir(path), "."+filepath.Base(path)+".tmp-*")
	if err != nil {
		return fmt.Errorf("create temp file for %s: %w", path, err)
	}
	tmpPath := f.Name()
	if _, err := f.Write(data); err != nil {
		f.Close()
		os.Remove(tmpPath)
		return fmt.Errorf("write temp file %s: %w", tmpPath, err)
	}
	if err := f.Close(); err != nil {
		os.Remove(tmpPath)
		return fmt.Errorf("close temp file %s: %w", tmpPath, err)
	}
	if err := os.Rename(tmpPath, path); err != nil {
		os.Remove(tmpPath)
		return fmt.Errorf("rename %s to %s: %w", tmpPath, path, err)
	}
	return nil
}
