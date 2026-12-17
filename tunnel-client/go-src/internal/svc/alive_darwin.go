//go:build darwin

package svc

import (
	"context"
	"os/exec"
	"path/filepath"
	"strconv"
	"strings"
	"time"
)

var psCheckTimeout = 2 * time.Second

func ProcessAliveState(pid int, expected ...string) ProcessState {
	if !processExists(pid) {
		return ProcessGone
	}
	comm, ok := commandOf(pid)
	if !ok {
		return ProcessUnknown
	}
	for _, expect := range expected {
		if commMatches(comm, expect) {
			return ProcessRunning
		}
	}
	return ProcessGone
}

func commandOf(pid int) (string, bool) {
	ctx, cancel := context.WithTimeout(context.Background(), psCheckTimeout)
	defer cancel()
	out, err := exec.CommandContext(ctx, "ps", "-p", strconv.Itoa(pid), "-o", "comm=").Output()
	comm := strings.TrimSpace(string(out))
	if err != nil || comm == "" {
		return "", false
	}
	return comm, true
}

func commMatches(comm, expect string) bool {
	return comm == expect || comm == filepath.Base(expect)
}
