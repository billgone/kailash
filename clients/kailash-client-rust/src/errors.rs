// Copyright (c) 2026 Yiting Qiang
// SPDX-License-Identifier: MIT

use std::fmt;

use crate::apis::{Error as GenError, ResponseContent};

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct KailashApiError {
        pub status: u16,
        pub message: String,
        pub message_key: Option<String>,
}

impl KailashApiError {
            pub fn of<T>(err: &GenError<T>) -> Option<Self> {
        match err {
            GenError::ResponseError(content) => Some(Self::from_response_content(content)),
            _ => None,
        }
    }

    fn from_response_content<T>(content: &ResponseContent<T>) -> Self {
        let status = content.status.as_u16();
        let body: Option<serde_json::Value> = serde_json::from_str(&content.content).ok();
        let json_str = |key: &str| {
            body.as_ref()
                .and_then(|b| b.get(key))
                .and_then(|v| v.as_str())
                .map(str::to_string)
        };
        KailashApiError {
            status,
            message: json_str("message")
                .unwrap_or_else(|| fallback_message(status, &content.status)),
            message_key: json_str("messageKey"),
        }
    }
}

fn fallback_message(status: u16, code: &reqwest::StatusCode) -> String {
    code.canonical_reason()
        .map(str::to_string)
        .unwrap_or_else(|| format!("HTTP {status}"))
}

impl fmt::Display for KailashApiError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "HTTP {}: {}", self.status, self.message)
    }
}

impl std::error::Error for KailashApiError {}
