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
#[allow(
    clippy::needless_return,
    clippy::derivable_impls,
    clippy::empty_docs,
    clippy::into_iter_on_ref
)]
pub mod models;
pub mod credentials;
pub mod errors;
pub mod wrapper;

pub use credentials::Credentials;
pub use errors::KailashApiError;
pub use wrapper::{KailashClient, KailashClientBuilder};
