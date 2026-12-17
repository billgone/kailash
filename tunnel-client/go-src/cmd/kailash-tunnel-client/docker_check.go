//
// Copyright (c) 2026 Yiting Qiang
// SPDX-License-Identifier: BUSL-1.1
//

package main

import (
	"context"
	"fmt"
	"os"
	"os/exec"
	"strings"
	"time"
)

const dockerContainerName = "kailash-tunnel-client"

const dockerQueryTimeout = 5 * time.Second

var dockerRunningContainersFn = dockerRunningContainers

var dockerMigrationWarnFn = dockerMigrationWarn

func dockerRunningContainers() []string {
	if _, err := exec.LookPath("docker"); err != nil {
		return nil
	}
	ctx, cancel := context.WithTimeout(context.Background(), dockerQueryTimeout)
	defer cancel()
	cmd := exec.CommandContext(ctx, "docker", "ps",
		"--filter", "name=^"+dockerContainerName+"$",
		"--filter", "status=running",
		"--format", "{{.Names}}")
	out, err := cmd.Output()
	if err != nil {
		return nil
	}
	var names []string
	for _, line := range strings.Split(string(out), "\n") {
		line = strings.TrimSpace(line)
		if line != "" {
			names = append(names, line)
		}
	}
	return names
}

func dockerMigrationWarn() {
	if len(dockerRunningContainersFn()) == 0 {
		return
	}
	fmt.Fprintln(os.Stderr, "warning: the Docker form of the tunnel client is still running (container kailash-tunnel-client); install does not stop it — migrate to the native form before use:")
	fmt.Fprintln(os.Stderr, "  1. Stop the Docker form: docker compose -f tunnel-client/docker-compose.yml down (or stop whatever script you used to run it).")
	fmt.Fprintln(os.Stderr, "  2. Fill the four values from your compose env file (server address, user, password, SOCKS port) into a native client.env.")
	fmt.Fprintln(os.Stderr, "  3. Install the native form (see the README section \"Migrating from the Docker form\").")
}
