// Copyright (c) 2026 Yiting Qiang
// SPDX-License-Identifier: MIT

use std::fmt;
use std::sync::atomic::{AtomicU64, AtomicU8, Ordering};
use std::sync::Arc;

use crate::apis::configuration::Configuration;
use crate::apis::slot_controller_api;
use crate::models::{AcquireRequest, Slot, SlotCredentials};
use crate::KailashClient;

const ACTIVE: u8 = 0;
const RELEASING: u8 = 1;
const RELEASED: u8 = 2;

fn state_error(observed: u8) -> SlotStateError {
    if observed == RELEASED {
        SlotStateError::Released
    } else {
        SlotStateError::Releasing
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SlotStateError {
        Releasing,
        Released,
}

impl fmt::Display for SlotStateError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::Releasing => f.write_str("slot is releasing"),
            Self::Released => f.write_str("slot is released"),
        }
    }
}

impl std::error::Error for SlotStateError {}

#[derive(Debug)]
pub enum SlotReleaseError {
        Api(Box<dyn std::error::Error + Send + Sync>),
        State(SlotStateError),
}

impl fmt::Display for SlotReleaseError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::Api(error) => fmt::Display::fmt(error, f),
            Self::State(error) => fmt::Display::fmt(error, f),
        }
    }
}

impl std::error::Error for SlotReleaseError {
    fn source(&self) -> Option<&(dyn std::error::Error + 'static)> {
        match self {
            Self::Api(error) => Some(error.as_ref()),
            Self::State(error) => Some(error),
        }
    }
}

struct ReleaseState {
    phase: AtomicU8,
    generation: AtomicU64,
}

impl ReleaseState {
    fn new() -> Arc<Self> {
        Arc::new(Self {
            phase: AtomicU8::new(ACTIVE),
            generation: AtomicU64::new(0),
        })
    }

        fn begin_release(&self) -> Result<u64, u8> {
        self.phase
            .compare_exchange(ACTIVE, RELEASING, Ordering::AcqRel, Ordering::Acquire)?;

        Ok(self.generation.fetch_add(1, Ordering::AcqRel))
    }

    fn complete(&self, generation: u64) {
        assert_eq!(self.generation.load(Ordering::Acquire), generation + 1);
        self.phase.store(RELEASED, Ordering::Release);
    }
}

struct ReleaseResetGuard {
    state: Arc<ReleaseState>,
    generation: u64,
}

impl ReleaseResetGuard {
    fn new(state: Arc<ReleaseState>, generation: u64) -> Self {
        Self { state, generation }
    }

    fn reset(&self) {

        if self.state.generation.load(Ordering::Acquire) != self.generation + 1 {
            return;
        }
        let _ = self.state.phase.compare_exchange(
            RELEASING,
            ACTIVE,
            Ordering::AcqRel,
            Ordering::Acquire,
        );
    }
}

impl Drop for ReleaseResetGuard {
    fn drop(&mut self) {
        self.reset();
    }
}

pub struct KailashSlot {
        pub slot: Slot,
    state: Arc<ReleaseState>,
    configuration: Configuration,
}

impl KailashSlot {
        pub async fn acquire(
        client: &KailashClient,
        request: AcquireRequest,
    ) -> Result<Self, Box<dyn std::error::Error>> {
        let slot = slot_controller_api::acquire(&client.configuration, request).await?;
        Ok(Self {
            slot,
            state: ReleaseState::new(),
            configuration: client.configuration.clone(),
        })
    }

            pub async fn release(&self) -> Result<(), SlotReleaseError> {
        let generation = match self.state.begin_release() {
            Ok(generation) => generation,
            Err(observed) => {
                return Err(SlotReleaseError::State(state_error(observed)));
            }
        };
        let _reset_on_drop = ReleaseResetGuard::new(Arc::clone(&self.state), generation);
        match slot_controller_api::release(&self.configuration, &self.slot.slot_id).await {
            Ok(()) => {
                self.state.complete(generation);
                Ok(())
            }

            Err(error) => Err(SlotReleaseError::Api(Box::new(error))),
        }
    }
}

impl fmt::Debug for KailashSlot {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(
            f,
            "KailashSlot(slot_id={}, resource_name={}, expires_at={:?}, urls={}, credentials={})",
            self.slot.slot_id,
            self.slot.resource_name,
            self.slot.expires_at,
            render_urls(self.slot.urls.as_ref()),
            render_credentials(self.slot.credentials.as_deref()),
        )
    }
}

fn render_urls(urls: Option<&std::collections::HashMap<String, String>>) -> String {
    let Some(urls) = urls else {
        return "null".to_string();
    };
    let entries: Vec<String> = urls
        .iter()
        .map(|(key, value)| {
            let rendered = if key.ends_with("Auth") {
                mask_auth_url(value)
            } else {
                value.clone()
            };
            format!("{key}={rendered}")
        })
        .collect();
    format!("{{{}}}", entries.join(", "))
}

fn mask_auth_url(url: &str) -> String {
    let Some(scheme_end) = url.find("://") else {
        return url.to_string();
    };
    let authority_start = scheme_end + 3;
    let authority_tail = &url[authority_start..];
    let authority_end = authority_tail
        .find(['/', '?', '#'])
        .map_or(url.len(), |offset| authority_start + offset);
    let authority = &url[authority_start..authority_end];
    let masked_authority = if let Some(at) = authority.rfind('@') {
        format!("***@{}", &authority[at + 1..])
    } else {
        authority.to_string()
    };
    format!(
        "{}{}{}",
        &url[..authority_start],
        masked_authority,
        mask_url_query(&url[authority_end..])
    )
}

fn mask_url_query(path_and_query: &str) -> String {
    let (before_fragment, fragment) = match path_and_query.find('#') {
        Some(fragment_start) => path_and_query.split_at(fragment_start),
        None => (path_and_query, ""),
    };
    let Some(query_start) = before_fragment.find('?') else {
        return path_and_query.to_string();
    };
    let mut rendered = before_fragment[..query_start + 1].to_string();
    for (index, pair) in before_fragment[query_start + 1..].split('&').enumerate() {
        if index > 0 {
            rendered.push('&');
        }
        if pair.starts_with("user=") {
            rendered.push_str("user=***");
        } else if pair.starts_with("password=") {
            rendered.push_str("password=***");
        } else {
            rendered.push_str(pair);
        }
    }
    rendered.push_str(fragment);
    rendered
}

fn render_credentials(credentials: Option<&SlotCredentials>) -> String {
    let Some(credentials) = credentials else {
        return "null".to_string();
    };
    format!(
        "username={}, password={}, token={}",
        mask_credential(credentials.username.as_deref()),
        mask_credential(credentials.password.as_deref()),
        mask_credential(credentials.token.as_deref()),
    )
}

fn mask_credential(value: Option<&str>) -> &'static str {
    match value {
        Some(value) if !value.is_empty() => "***",
        _ => "null",
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cas_failure_only_reports_released_for_released_state() {
        assert_eq!(state_error(ACTIVE), SlotStateError::Releasing);
        assert_eq!(state_error(RELEASING), SlotStateError::Releasing);
        assert_eq!(state_error(RELEASED), SlotStateError::Released);
        assert_eq!(state_error(u8::MAX), SlotStateError::Releasing);
    }

    #[test]
    fn stale_release_guard_cannot_reset_a_later_generation() {
        let state = ReleaseState::new();
        let first_generation = state.begin_release().expect("first release");
        let stale_guard = ReleaseResetGuard::new(Arc::clone(&state), first_generation);

        stale_guard.reset();
        let second_generation = state.begin_release().expect("second release");
        assert_ne!(first_generation, second_generation);
        assert_eq!(state.phase.load(Ordering::Acquire), RELEASING);

        drop(stale_guard);
        assert_eq!(state.phase.load(Ordering::Acquire), RELEASING);

        ReleaseResetGuard::new(Arc::clone(&state), second_generation).reset();
        assert_eq!(state.phase.load(Ordering::Acquire), ACTIVE);
    }

    #[test]
    fn release_guard_never_resets_released_state() {
        let state = ReleaseState::new();
        let generation = state.begin_release().expect("release");
        state.complete(generation);
        let guard = ReleaseResetGuard::new(Arc::clone(&state), generation);
        drop(guard);
        assert_eq!(state.phase.load(Ordering::Acquire), RELEASED);
    }
}
