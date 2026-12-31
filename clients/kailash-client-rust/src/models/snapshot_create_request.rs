use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct SnapshotCreateRequest {
    #[serde(
        rename = "autoDeleteOnRelease",
        skip_serializing_if = "Option::is_none"
    )]
    pub auto_delete_on_release: Option<bool>,
}

impl SnapshotCreateRequest {
    pub fn new() -> SnapshotCreateRequest {
        SnapshotCreateRequest {
            auto_delete_on_release: None,
        }
    }
}
