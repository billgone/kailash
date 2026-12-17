//go:build !windows
// +build !windows

package config

import "os"

func ensureDirPerm(dir string) error {
	fi, err := os.Stat(dir)
	if err != nil {
		if os.IsNotExist(err) {
			return nil
		}
		return err
	}
	perm := fi.Mode().Perm()
	if perm&0077 == 0 {
		return nil
	}
	return os.Chmod(dir, perm&0700)
}

func syncDir(dir string) error {
	d, err := os.Open(dir)
	if err != nil {
		return err
	}
	syncErr := d.Sync()
	closeErr := d.Close()
	if syncErr != nil {
		return syncErr
	}
	return closeErr
}

func verifyPerm(fi os.FileInfo) bool {
	return fi.Mode().IsRegular() && fi.Mode().Perm() == 0600
}
