//go:build windows

package run

import (
	"os"

	"github.com/billgone/kailash/tunnel-client/internal/i18n"
)

func checkExecutableForm(fi os.FileInfo, path string) error {
	handle, err := os.Open(path)
	if err != nil {
		return i18n.Errorf("failed to start chisel: cannot open %s: %w", path, err)
	}
	defer handle.Close()
	header := make([]byte, 2)
	if _, err := handle.Read(header); err != nil {
		return i18n.Errorf("failed to start chisel: cannot read %s: %w", path, err)
	}
	if header[0] != 'M' || header[1] != 'Z' {
		return i18n.Errorf(
			"failed to start chisel: %s is not a Windows executable (missing MZ header)",
			path,
		)
	}
	return nil
}
