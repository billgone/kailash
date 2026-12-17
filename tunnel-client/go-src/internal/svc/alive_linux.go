//go:build linux

package svc

import (
	"os"
	"path/filepath"
	"strconv"
	"strings"
)

const deletedSuffix = " (deleted)"

func ProcessAliveState(pid int, expected ...string) ProcessState {
	if !processExists(pid) {
		return ProcessGone
	}

	actual, err := os.Readlink("/proc/" + strconv.Itoa(pid) + "/exe")
	if err != nil {
		return ProcessGone
	}

	actual = strings.TrimSuffix(actual, deletedSuffix)

	for _, expect := range expected {
		if realPath(actual) == realPath(expect) {
			return ProcessRunning
		}
	}
	return ProcessGone
}

func realPath(p string) string {
	if r, err := filepath.EvalSymlinks(p); err == nil {
		return r
	}
	return p
}
