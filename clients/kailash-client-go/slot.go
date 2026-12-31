// Copyright (c) 2026 Yiting Qiang
// SPDX-License-Identifier: MIT

package kailashclient

import (
	"context"
	"errors"
	"fmt"
	"sort"
	"strings"
	"sync/atomic"
)

const (
	slotStateActive int32 = iota
	slotStateReleasing
	slotStateReleased
)

var (
	ErrSlotReleasing = errors.New("kailashclient: slot is being released")

	ErrSlotReleased = errors.New("kailashclient: slot already released")
)

type KailashSlot struct {
	*Slot
	client *KailashClient
	state  atomic.Int32
}

func AcquireSlot(ctx context.Context, client *KailashClient, acquireRequest AcquireRequest) (*KailashSlot, error) {
	slot, _, err := client.SlotControllerAPI.Acquire(ctx).AcquireRequest(acquireRequest).Execute()
	if err != nil {
		return nil, err
	}
	return &KailashSlot{Slot: slot, client: client}, nil
}

func (s *KailashSlot) Release(ctx context.Context) error {
	if !s.state.CompareAndSwap(slotStateActive, slotStateReleasing) {
		return s.releaseConflictError()
	}
	_, err := s.client.SlotControllerAPI.Release(ctx, s.SlotId).Execute()
	if err != nil {
		s.state.Store(slotStateActive)
		return err
	}
	s.state.Store(slotStateReleased)
	return nil
}

func (s *KailashSlot) releaseConflictError() error {
	if s.state.Load() == slotStateReleased {
		return ErrSlotReleased
	}
	return ErrSlotReleasing
}

func (s *KailashSlot) String() string {
	return s.render()
}

func (s *KailashSlot) GoString() string {
	return s.render()
}

func (s *KailashSlot) render() string {
	if s == nil {
		return "kailashclient.KailashSlot<nil>"
	}
	return fmt.Sprintf("kailashclient.KailashSlot{slotId:%q resourceName=%q expiresAt=%q urls=%s credentials=%s}",
		s.SlotId, s.ResourceName, s.ExpiresAt.Format("2006-01-02T15:04:05Z07:00"), s.renderURLs(), s.renderCredentials())
}

func (s *KailashSlot) renderURLs() string {
	if s.Slot == nil || s.Slot.Urls == nil {
		return "null"
	}
	keys := make([]string, 0, len(s.Slot.Urls))
	for key := range s.Slot.Urls {
		keys = append(keys, key)
	}
	sort.Strings(keys)
	parts := make([]string, 0, len(keys))
	for _, key := range keys {
		value := s.Slot.Urls[key]
		if strings.HasSuffix(key, "Auth") {
			value = maskAuthURL(value)
		}
		parts = append(parts, fmt.Sprintf("%s=%q", key, value))
	}
	return "{" + strings.Join(parts, " ") + "}"
}

func maskAuthURL(value string) string {
	schemeEnd := strings.Index(value, "://")
	if schemeEnd < 0 {
		return value
	}
	authorityStart := schemeEnd + 3
	authorityEnd := len(value)
	if offset := strings.IndexAny(value[authorityStart:], "/?#"); offset >= 0 {
		authorityEnd = authorityStart + offset
	}
	authority := value[authorityStart:authorityEnd]
	if at := strings.LastIndex(authority, "@"); at >= 0 {
		authority = "[REDACTED]@" + authority[at+1:]
	}
	return value[:authorityStart] + authority + maskAuthQuery(value[authorityEnd:])
}

func maskAuthQuery(suffix string) string {
	queryStart := strings.Index(suffix, "?")
	if queryStart < 0 {
		return suffix
	}
	queryEnd := len(suffix)
	if fragmentStart := strings.Index(suffix, "#"); fragmentStart >= 0 {
		queryEnd = fragmentStart
	}
	if queryStart > queryEnd {
		return suffix
	}
	query := suffix[queryStart+1 : queryEnd]
	pairs := strings.Split(query, "&")
	for i, pair := range pairs {
		key, _, found := strings.Cut(pair, "=")
		if found && (key == "user" || key == "password") {
			pairs[i] = key + "=[REDACTED]"
		}
	}
	return suffix[:queryStart+1] + strings.Join(pairs, "&") + suffix[queryEnd:]
}

func (s *KailashSlot) renderCredentials() string {
	if s.Slot == nil || s.Slot.Credentials == nil {
		return "null"
	}
	credentials := s.Slot.Credentials
	return fmt.Sprintf("{username=%s password=%s token=%s}",
		maskCredential(credentials.Username), maskCredential(credentials.Password), maskCredential(credentials.Token))
}

func maskCredential(value *string) string {
	if value == nil || *value == "" {
		return "null"
	}
	return "[REDACTED]"
}
