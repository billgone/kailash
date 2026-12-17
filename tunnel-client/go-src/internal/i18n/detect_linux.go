//
// Copyright (c) 2026 Yiting Qiang
// SPDX-License-Identifier: BUSL-1.1
//

//go:build linux

package i18n

import "os"

func platformLanguage() Language {
	for _, key := range []string{"LC_ALL", "LC_MESSAGES", "LANG"} {
		if v := os.Getenv(key); v != "" {
			return normalize(v)
		}
	}
	return En
}
