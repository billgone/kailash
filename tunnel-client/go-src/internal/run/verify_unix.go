//go:build !windows

package run

import (
	"os"

	"github.com/billgone/kailash/tunnel-client/internal/i18n"
)

func checkExecutableForm(fi os.FileInfo, path string) error {
	if fi.Mode()&0111 == 0 {
		return i18n.Errorf("failed to start chisel: %s is not executable", path)
	}
	return nil
}
