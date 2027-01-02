use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct MinioSlotSpec {
        #[serde(rename = "bucket", skip_serializing_if = "Option::is_none")]
    pub bucket: Option<String>,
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
    pub seed: Option<Box<models::MinioSeedSpec>>,
        #[serde(rename = "timeoutSeconds")]
    pub timeout_seconds: i32,
        #[serde(rename = "version", skip_serializing_if = "Option::is_none")]
    pub version: Option<String>,
}

impl MinioSlotSpec {
    pub fn new(caller_app: String, caller_run: String, timeout_seconds: i32) -> MinioSlotSpec {
        MinioSlotSpec {
            bucket: None,
            caller_app,
            caller_run,
            category: None,
            pool: None,
            precreate_resource: None,
            requested_credentials: None,
            seed: None,
            timeout_seconds,
            version: None,
        }
    }
}
