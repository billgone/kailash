// Copyright (c) 2026 Yiting Qiang
// SPDX-License-Identifier: MIT

package kailashclient

import "fmt"

const (
	credentialKindPassword = "password"
	credentialKindToken    = "token"
	credentialKindNone     = "none"
)

type Credentials struct {
	kind     string
	username string
	password string
	token    string
}

func Password(username, password string) Credentials {
	return Credentials{
		kind:     credentialKindPassword,
		username: username,
		password: password,
	}
}

func Token(token string) Credentials {
	return Credentials{kind: credentialKindToken, token: token}
}

func NoCredentials() Credentials {
	return Credentials{kind: credentialKindNone}
}

func (c Credentials) Kind() string {
	return c.kind
}

func (c Credentials) String() string {
	return fmt.Sprintf("{kind:%s username:%q password:[REDACTED] token:[REDACTED]}", c.kind, c.username)
}

func (c Credentials) GoString() string {
	return fmt.Sprintf("kailashclient.Credentials{kind:%q, username:%q, password:%q, token:%q}",
		c.kind, c.username, "[REDACTED]", "[REDACTED]")
}
