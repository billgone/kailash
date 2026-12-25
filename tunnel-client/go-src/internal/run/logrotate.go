package run

import (
	"errors"
	"os"

	"github.com/billgone/kailash/tunnel-client/internal/i18n"
)

var rotateSizeLimit int64 = 5 << 20

func rotateLogIfNeeded(path string) error {
	fi, err := os.Stat(path)
	if errors.Is(err, os.ErrNotExist) {
		return nil
	}
	if err != nil {
		return i18n.Errorf("stat log %s: %w", path, err)
	}
	if fi.Size() <= rotateSizeLimit {
		return nil
	}
	for _, step := range [][2]string{
		{path + ".2", path + ".3"},
		{path + ".1", path + ".2"},
		{path, path + ".1"},
	} {
		if err := os.Rename(step[0], step[1]); err != nil && !errors.Is(err, os.ErrNotExist) {
			return i18n.Errorf("rotate log %s to %s failed: %w", step[0], step[1], err)
		}
	}
	return nil
}
