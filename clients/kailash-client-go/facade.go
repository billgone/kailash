// Copyright (c) 2026 Yiting Qiang
// SPDX-License-Identifier: MIT

package kailashclient

import (
	"context"
	"encoding/base64"
	"fmt"
)

func NewKailashClient(baseURL string, auth ...string) *KailashFacade {
	cfg := NewConfiguration()
	cfg.Servers = ServerConfigurations{{URL: baseURL}}
	f := &KailashFacade{
		APIClient:   NewAPIClient(cfg),
		basicHeader: "",
	}
	if len(auth) == 2 {
		f.basicHeader = "Basic " + base64.StdEncoding.EncodeToString([]byte(auth[0]+":"+auth[1]))
		cfg.AddDefaultHeader("Authorization", f.basicHeader)
	}
	return f
}

type KailashFacade struct {
	*APIClient
	basicHeader string
}

func (f *KailashFacade) Login(ctx context.Context, username, password string) error {
	req := f.AuthControllerAPI.Login(ctx)
	req = req.LoginRequest(LoginRequest{Username: username, Password: password})
	result, _, err := req.Execute()
	if err != nil {
		return fmt.Errorf("kailash login: %w", err)
	}
	if result == nil || result.Token == nil {
		return fmt.Errorf("kailash login: empty token in response")
	}
	f.APIClient.GetConfig().AddDefaultHeader("Authorization", "Bearer "+*result.Token)
	return nil
}

func (f *KailashFacade) Logout(ctx context.Context) error {
	defer func() {
		if f.basicHeader != "" {
			f.APIClient.GetConfig().AddDefaultHeader("Authorization", f.basicHeader)
		} else {
			delete(f.APIClient.GetConfig().DefaultHeader, "Authorization")
		}
	}()
	_, err := f.AuthControllerAPI.Logout(ctx).Execute()
	return err
}
