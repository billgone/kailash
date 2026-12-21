// Copyright (c) 2026 Yiting Qiang
// SPDX-License-Identifier: MIT

package kailashclient

import (
	"context"
	"errors"
	"fmt"
	"net/http"
	"strings"
	"time"
)

type KailashClientBuilder struct {
	baseURL     string
	credentials Credentials
	timeout     time.Duration
	timeoutSet  bool
	httpClient  *http.Client
}

func NewKailashClientBuilder(baseURL string, credentials Credentials) *KailashClientBuilder {
	return &KailashClientBuilder{baseURL: baseURL, credentials: credentials}
}

func (b *KailashClientBuilder) Timeout(d time.Duration) *KailashClientBuilder {
	b.timeout = d
	b.timeoutSet = true
	return b
}

func (b *KailashClientBuilder) HTTPClient(hc *http.Client) *KailashClientBuilder {
	b.httpClient = hc
	return b
}

func (b *KailashClientBuilder) Build(ctx context.Context) (*KailashClient, error) {
	kind := b.credentials.Kind()
	if kind != credentialKindPassword && kind != credentialKindToken && kind != credentialKindNone {
		return nil, errors.New("kailashclient: credentials is required")
	}

	cfg := b.configuration()
	switch kind {
	case credentialKindPassword:
		token, err := loginToken(ctx, NewAPIClient(cfg), b.credentials.username, b.credentials.password)
		if err != nil {
			return nil, err
		}
		cfg.AddDefaultHeader("Authorization", "Bearer "+token)
	case credentialKindToken:

		if strings.TrimSpace(b.credentials.token) == "" {
			return nil, errors.New("kailashclient: token is required (null, empty and blank are rejected)")
		}
		cfg.AddDefaultHeader("Authorization", "Bearer "+b.credentials.token)
	}
	return &KailashClient{APIClient: NewAPIClient(cfg)}, nil
}

func (b *KailashClientBuilder) configuration() *Configuration {
	httpClient := b.httpClient
	if httpClient == nil {
		httpClient = &http.Client{}
	} else {
		copied := *httpClient
		httpClient = &copied
	}
	if b.timeoutSet {
		httpClient.Timeout = b.timeout
	}

	cfg := NewConfiguration()
	cfg.Servers = ServerConfigurations{{URL: b.baseURL}}
	cfg.HTTPClient = httpClient
	return cfg
}

type KailashClient struct {
	*APIClient
}

func (c *KailashClient) Login(ctx context.Context, username, password string) error {
	token, err := loginToken(ctx, c.APIClient, username, password)
	if err != nil {
		return err
	}
	c.APIClient.GetConfig().AddDefaultHeader("Authorization", "Bearer "+token)
	return nil
}

func (c *KailashClient) Logout(ctx context.Context) error {
	defer c.APIClient.GetConfig().DeleteDefaultHeader("Authorization")
	_, err := c.AuthControllerAPI.Logout(ctx).Execute()
	return err
}

func loginToken(ctx context.Context, apiClient *APIClient, username, password string) (string, error) {
	req := apiClient.AuthControllerAPI.Login(ctx)
	result, _, err := req.LoginRequest(LoginRequest{Username: username, Password: password}).Execute()
	if err != nil {
		return "", fmt.Errorf("kailash login: %w", err)
	}
	if result == nil || result.Token == nil || strings.TrimSpace(*result.Token) == "" {
		return "", errors.New("kailash login: missing token in response")
	}
	return *result.Token, nil
}
