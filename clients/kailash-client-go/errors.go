// Copyright (c) 2026 Yiting Qiang
// SPDX-License-Identifier: MIT

package kailashclient

import (
	"encoding/json"
	"errors"
	"fmt"
	"net/http"
)

type ApiError struct {
	Status     int
	Message    string
	MessageKey string
}

func (e *ApiError) Error() string {
	return fmt.Sprintf("kailash: HTTP %d: %s", e.Status, e.Message)
}

type errorResponseBody struct {
	Message    string `json:"message"`
	MessageKey string `json:"messageKey"`
}

func AsApiError(resp *http.Response, err error) *ApiError {
	if err == nil {
		return nil
	}
	status := 0
	if resp != nil {
		status = resp.StatusCode
	}
	apiErr := &ApiError{Status: status, Message: fallbackMessage(status, err)}
	var genErr *GenericOpenAPIError
	if errors.As(err, &genErr) {
		var body errorResponseBody
		if jsonErr := json.Unmarshal(genErr.Body(), &body); jsonErr == nil {
			if body.Message != "" {
				apiErr.Message = body.Message
			}
			apiErr.MessageKey = body.MessageKey
		}
	}
	return apiErr
}

func fallbackMessage(status int, err error) string {
	if text := http.StatusText(status); text != "" {
		return text
	}
	if status > 0 {
		return fmt.Sprintf("HTTP %d", status)
	}
	return err.Error()
}
