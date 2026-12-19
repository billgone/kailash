use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct AgentMetricsRefreshResult {
    #[serde(rename = "agentId", skip_serializing_if = "Option::is_none")]
    pub agent_id: Option<String>,
    #[serde(rename = "elapsedMs", skip_serializing_if = "Option::is_none")]
    pub elapsed_ms: Option<i64>,
    #[serde(rename = "familyCount", skip_serializing_if = "Option::is_none")]
    pub family_count: Option<i32>,
    #[serde(rename = "outcome", skip_serializing_if = "Option::is_none")]
    pub outcome: Option<String>,
    #[serde(rename = "reason", skip_serializing_if = "Option::is_none")]
    pub reason: Option<String>,
}

impl AgentMetricsRefreshResult {
    pub fn new() -> AgentMetricsRefreshResult {
        AgentMetricsRefreshResult {
            agent_id: None,
            elapsed_ms: None,
            family_count: None,
            outcome: None,
            reason: None,
        }
    }
}
