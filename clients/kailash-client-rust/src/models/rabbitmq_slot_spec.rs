use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct RabbitmqSlotSpec {
        #[serde(rename = "callerApp")]
    pub caller_app: String,
        #[serde(rename = "callerRun")]
    pub caller_run: String,
    #[serde(rename = "category", skip_serializing_if = "Option::is_none")]
    pub category: Option<String>,
    #[serde(rename = "pool", skip_serializing_if = "Option::is_none")]
    pub pool: Option<Box<models::PoolSpec>>,
        #[serde(rename = "precreateResource", skip_serializing_if = "Option::is_none")]
    pub precreate_resource: Option<bool>,
    #[serde(
        rename = "requestedCredentials",
        skip_serializing_if = "Option::is_none"
    )]
    pub requested_credentials: Option<Box<models::SlotCredentials>>,
    #[serde(rename = "seed", skip_serializing_if = "Option::is_none")]
    pub seed: Option<Box<models::RabbitmqSeedSpec>>,
        #[serde(rename = "timeoutSeconds")]
    pub timeout_seconds: i32,
        #[serde(rename = "version", skip_serializing_if = "Option::is_none")]
    pub version: Option<String>,
        #[serde(rename = "vhostName", skip_serializing_if = "Option::is_none")]
    pub vhost_name: Option<String>,
}

impl RabbitmqSlotSpec {
    pub fn new(caller_app: String, caller_run: String, timeout_seconds: i32) -> RabbitmqSlotSpec {
        RabbitmqSlotSpec {
            caller_app,
            caller_run,
            category: None,
            pool: None,
            precreate_resource: None,
            requested_credentials: None,
            seed: None,
            timeout_seconds,
            version: None,
            vhost_name: None,
        }
    }
}
