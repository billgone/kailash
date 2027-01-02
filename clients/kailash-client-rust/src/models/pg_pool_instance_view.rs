use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct PgPoolInstanceView {
    #[serde(rename = "capacity", skip_serializing_if = "Option::is_none")]
    pub capacity: Option<i32>,
    #[serde(rename = "instanceName", skip_serializing_if = "Option::is_none")]
    pub instance_name: Option<String>,
    #[serde(rename = "lastError", skip_serializing_if = "Option::is_none")]
    pub last_error: Option<String>,
    #[serde(rename = "oldestWaitSeconds", skip_serializing_if = "Option::is_none")]
    pub oldest_wait_seconds: Option<f64>,
    #[serde(rename = "poolCapacity", skip_serializing_if = "Option::is_none")]
    pub pool_capacity: Option<i32>,
    #[serde(rename = "stateCounts", skip_serializing_if = "Option::is_none")]
    pub state_counts: Option<std::collections::HashMap<String, i64>>,
}

impl PgPoolInstanceView {
    pub fn new() -> PgPoolInstanceView {
        PgPoolInstanceView {
            capacity: None,
            instance_name: None,
            last_error: None,
            oldest_wait_seconds: None,
            pool_capacity: None,
            state_counts: None,
        }
    }
}
