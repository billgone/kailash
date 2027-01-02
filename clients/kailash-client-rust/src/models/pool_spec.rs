use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct PoolSpec {
        #[serde(rename = "empty", skip_serializing_if = "Option::is_none")]
    pub empty: Option<bool>,
        #[serde(rename = "initialized", skip_serializing_if = "Option::is_none")]
    pub initialized: Option<bool>,
}

impl PoolSpec {
    pub fn new() -> PoolSpec {
        PoolSpec {
            empty: None,
            initialized: None,
        }
    }
}
