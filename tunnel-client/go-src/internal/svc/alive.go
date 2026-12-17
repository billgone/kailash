package svc

import "fmt"

type ProcessState int

const (
	ProcessRunning ProcessState = iota

	ProcessGone

	ProcessUnknown
)

func (s ProcessState) String() string {
	switch s {
	case ProcessRunning:
		return "running"
	case ProcessGone:
		return "gone"
	case ProcessUnknown:
		return "unknown"
	default:
		return fmt.Sprintf("ProcessState(%d)", int(s))
	}
}

func ProcessAlive(pid int, expected ...string) bool {
	st := ProcessAliveState(pid, expected...)
	return st == ProcessRunning || st == ProcessUnknown
}
