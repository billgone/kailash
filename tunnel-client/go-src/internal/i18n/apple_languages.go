//
// Copyright (c) 2026 Yiting Qiang
// SPDX-License-Identifier: BUSL-1.1
//

package i18n

import "strings"

func firstAppleLanguagesEntry(out string) string {
	fields := strings.FieldsFunc(out, func(r rune) bool {
		return r == '\n' || r == '\r' || r == ',' || r == '(' || r == ')' || r == '"' || r == ' '
	})
	for _, field := range fields {
		if field != "" {
			return field
		}
	}
	return ""
}
