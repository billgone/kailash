use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct AgentMetricsRefreshResponse {
    #[serde(rename = "failed", skip_serializing_if = "Option::is_none")]
    pub failed: Option<i32>,
    #[serde(rename = "results", skip_serializing_if = "Option::is_none")]
    pub results: Option<Vec<models::AgentMetricsRefreshResult>>,
    #[serde(rename = "skipped", skip_serializing_if = "Option::is_none")]
    pub skipped: Option<i32>,
    #[serde(rename = "succeeded", skip_serializing_if = "Option::is_none")]
    pub succeeded: Option<i32>,
}

impl AgentMetricsRefreshResponse {
    pub fn new() -> AgentMetricsRefreshResponse {
        AgentMetricsRefreshResponse {
            failed: None,
            results: None,
            skipped: None,
            succeeded: None,
        }
    }
}
