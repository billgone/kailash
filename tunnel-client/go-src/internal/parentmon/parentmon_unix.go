//go:build !windows

package parentmon

import "syscall"

type Monitor struct {
	ppid0 int
}

func newMonitor() (*Monitor, error) {
	return &Monitor{ppid0: syscall.Getppid()}, nil
}

func (m *Monitor) Alive() bool {
	return syscall.Getppid() == m.ppid0
}
