package config

import (
	"os"
	"path/filepath"
	"strconv"
	"strings"

	"github.com/billgone/kailash/tunnel-client/internal/i18n"
)

const FileName = "client.env"

type SavedButError struct {
	Path string
	Err  error
}

func (e *SavedButError) Error() string { return e.Err.Error() }

func (e *SavedButError) Unwrap() error { return e.Err }

func Render(cfg *Config) []byte {
	var b strings.Builder
	for _, kv := range []struct {
		key string
		val string
	}{
		{KeyServer, cfg.Server},
		{KeyUser, cfg.User},
		{KeyPassword, cfg.Password},
		{KeySocksPort, strconv.Itoa(cfg.SocksPort)},
	} {
		b.WriteString(kv.key)
		b.WriteByte('=')
		b.WriteString(kv.val)
		b.WriteByte('\n')
	}
	if len(cfg.ExtraDialTargets) > 0 {
		b.WriteString(KeyExtraDialTargets)
		b.WriteByte('=')
		b.WriteString(strings.Join(cfg.ExtraDialTargets, ","))
		b.WriteByte('\n')
	}
	return []byte(b.String())
}

func Save(dir string, cfg *Config) error {
	return saveFile(filepath.Join(dir, FileName), cfg, true)
}

func SaveSystemConfig(path string, cfg *Config) error {
	return saveFile(path, cfg, false)
}

func saveFile(target string, cfg *Config, manageDirPerm bool) error {
	if err := Validate(cfg); err != nil {
		return err
	}

	dir := filepath.Dir(target)
	base := filepath.Base(target)

	_, statErr := os.Stat(dir)
	if statErr != nil && !os.IsNotExist(statErr) {
		return statErr
	}
	existed := statErr == nil
	if manageDirPerm {
		if err := os.MkdirAll(dir, 0700); err != nil {
			return err
		}
		if existed {
			if err := ensureDirPerm(dir); err != nil {
				return err
			}
		} else if err := os.Chmod(dir, 0700); err != nil {
			return err
		}
	} else if !existed {
		return i18n.Errorf("directory %s does not exist; refusing to save (the directory of the system-level configuration is provided by the system)", dir)
	}

	stale, _ := filepath.Glob(filepath.Join(dir, base+".tmp-*"))
	for _, path := range stale {
		_ = os.Remove(path)
	}

	fi, err := os.Lstat(target)
	if err == nil {
		if fi.Mode()&os.ModeSymlink != 0 {
			return i18n.Errorf("%s is a symbolic link; refusing to write", base)
		}
		if !fi.Mode().IsRegular() {
			return i18n.Errorf("%s already exists and is not a regular file; refusing to overwrite", base)
		}
	} else if !os.IsNotExist(err) {
		return err
	}

	tmp, err := os.CreateTemp(dir, base+".tmp-*")
	if err != nil {
		return err
	}
	if err := tmp.Chmod(0600); err != nil {
		tmp.Close()
		os.Remove(tmp.Name())
		return err
	}

	if _, err := tmp.Write(Render(cfg)); err != nil {
		tmp.Close()
		os.Remove(tmp.Name())
		return err
	}
	if err := tmp.Sync(); err != nil {
		tmp.Close()
		os.Remove(tmp.Name())
		return err
	}
	if err := tmp.Close(); err != nil {
		os.Remove(tmp.Name())
		return err
	}

	if err := os.Rename(tmp.Name(), target); err != nil {
		os.Remove(tmp.Name())
		return err
	}

	if err := syncDir(dir); err != nil {
		return &SavedButError{Path: target,
			Err: i18n.Errorf("configuration written to %s, but syncing the directory failed: %w", target, err)}
	}

	fi, err = os.Lstat(target)
	if err != nil {
		return &SavedButError{Path: target,
			Err: i18n.Errorf("configuration written to %s, but the post-save permission check failed (failed to stat the file: %w)", target, err)}
	}
	if !verifyPerm(fi) {
		return &SavedButError{Path: target,
			Err: i18n.Errorf("configuration written to %s, but the post-save permission check failed (actual mode: %s)", target, fi.Mode())}
	}
	return nil
}
