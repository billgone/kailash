//
// Copyright (c) 2026 Yiting Qiang
// SPDX-License-Identifier: BUSL-1.1
//

//go:build windows

package i18n

import "golang.org/x/sys/windows"

func platformLanguage() Language {
	if langs, err := windows.GetUserPreferredUILanguages(0); err == nil && len(langs) > 0 {
		return normalize(langs[0])
	}
	if langs, err := windows.GetSystemPreferredUILanguages(0); err == nil && len(langs) > 0 {
		return normalize(langs[0])
	}
	return En
}
