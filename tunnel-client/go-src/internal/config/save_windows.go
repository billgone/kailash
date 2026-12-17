//go:build windows
// +build windows

package config

import "os"

func ensureDirPerm(dir string) error {
	return nil
}

func syncDir(dir string) error {
	return nil
}

func verifyPerm(fi os.FileInfo) bool {
	return true
}
