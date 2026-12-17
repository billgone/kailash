//
// Copyright (c) 2026 Yiting Qiang
// SPDX-License-Identifier: BUSL-1.1
//

//go:build darwin

package i18n

import (
	"context"
	"os"
	"os/exec"
	"strings"
	"sync"
	"time"
)

var (
	darwinLocaleOnce sync.Once
	darwinLocale     string

	darwinDefaults = func(key string) (string, error) {
		ctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
		defer cancel()
		out, err := exec.CommandContext(ctx, "defaults", "read", "-g", key).Output()
		return string(out), err
	}
)

func platformLanguage() Language {
	for _, key := range []string{"LC_ALL", "LC_MESSAGES", "LANG"} {
		if v := os.Getenv(key); v != "" {
			return normalize(v)
		}
	}
	darwinLocaleOnce.Do(func() {
		if out, err := darwinDefaults("AppleLanguages"); err == nil {
			darwinLocale = firstAppleLanguagesEntry(out)
		}
		if darwinLocale == "" {
			if out, err := darwinDefaults("AppleLocale"); err == nil {
				darwinLocale = strings.TrimSpace(out)
			}
		}
	})
	if darwinLocale == "" {
		return En
	}
	return normalize(darwinLocale)
}
