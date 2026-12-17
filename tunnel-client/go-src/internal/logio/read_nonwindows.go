//go:build !windows

package logio

import "os"

func openForRead(path string) (*os.File, error) {
	return os.Open(path)
}
