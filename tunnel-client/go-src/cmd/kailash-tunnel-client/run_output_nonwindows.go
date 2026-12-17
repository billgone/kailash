//go:build !windows

package main

import (
	"os"

	"github.com/qiangyt/kailash/tunnel-client/internal/config"
)

func redirectRunOutput(config.Layout) error { return nil }

func usePreparedRunOutput(*os.File) {}
