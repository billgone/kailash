// Copyright (c) 2026 Yiting Qiang
// SPDX-License-Identifier: MIT

#![allow(unused_imports)]
#![allow(clippy::too_many_arguments)]

#[allow(
    clippy::needless_return,
    clippy::derivable_impls,
    clippy::empty_docs,
    clippy::into_iter_on_ref
)]
pub mod apis;
pub mod credentials;
pub mod errors;
#[allow(
    clippy::needless_return,
    clippy::derivable_impls,
    clippy::empty_docs,
    clippy::into_iter_on_ref
)]
pub mod models;
pub mod slot;
pub mod wrapper;

pub use credentials::Credentials;
pub use errors::KailashApiError;
pub use slot::{KailashSlot, SlotReleaseError, SlotStateError};
pub use wrapper::{KailashClient, KailashClientBuilder};
