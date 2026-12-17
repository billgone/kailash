package parentmon

import (
	"os"
	"time"
)

const EnvSwitch = "KAILASH_TUNNEL_CLIENT_PARENT_MONITOR"

func Requested() bool {
	return os.Getenv(EnvSwitch) == "1"
}

func New() (*Monitor, error) {
	return newMonitor()
}

func parentPresent(openable bool, parentCreated, childCreated time.Time) bool {
	if !openable {
		return true
	}
	return !parentCreated.After(childCreated)
}
