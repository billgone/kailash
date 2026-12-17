//
// Copyright (c) 2026 Yiting Qiang
// SPDX-License-Identifier: BUSL-1.1
//

package i18n

import (
	"fmt"
	"os"
	"sync"
)

var fmtErrorf = fmt.Errorf

var fmtSprintf = fmt.Sprintf

type Language string

const (
	En Language = "en"
	Zh Language = "zh"
)

var (
	languageOnce   sync.Once
	activeLanguage = En

	zhTable   = map[string]string{}
	tableLock sync.RWMutex
)

func RegisterZh(pairs map[string]string) {
	tableLock.Lock()
	defer tableLock.Unlock()
	for en, zh := range pairs {
		if _, dup := zhTable[en]; dup {
			panic("i18n: duplicate zh entry for " + en)
		}
		zhTable[en] = zh
	}
}

func SetLanguage(lang Language) {
	languageOnce.Do(func() {})
	tableLock.Lock()
	activeLanguage = lang
	tableLock.Unlock()
}

func ActiveLanguage() Language {
	languageOnce.Do(func() {
		activeLanguage = detectLanguage()
	})
	tableLock.RLock()
	defer tableLock.RUnlock()
	return activeLanguage
}

func Tr(msg string) string {
	if ActiveLanguage() != Zh {
		return msg
	}
	tableLock.RLock()
	defer tableLock.RUnlock()
	if zh, ok := zhTable[msg]; ok {
		return zh
	}
	return msg
}

func Errorf(format string, args ...any) error {
	return fmtErrorf(Tr(format), args...)
}

func Trf(format string, args ...any) string {
	if len(args) == 0 {
		return Tr(format)
	}
	return fmtSprintf(Tr(format), args...)
}

func normalize(locale string) Language {
	if len(locale) >= 2 && (locale[0] == 'z' || locale[0] == 'Z') && (locale[1] == 'h' || locale[1] == 'H') {
		return Zh
	}
	return En
}

func detectLanguage() Language {
	if forced := os.Getenv("KAILASH_LANG"); forced != "" {
		return normalize(forced)
	}
	return platformLanguage()
}
