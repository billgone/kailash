use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct MysqlSlotSpec {
        #[serde(rename = "callerApp")]
    pub caller_app: String,
        #[serde(rename = "callerRun")]
    pub caller_run: String,
    #[serde(rename = "category", skip_serializing_if = "Option::is_none")]
    pub category: Option<String>,
        #[serde(
        rename = "createSchemaPrivilege",
        skip_serializing_if = "Option::is_none"
    )]
    pub create_schema_privilege: Option<bool>,
        #[serde(rename = "databaseName", skip_serializing_if = "Option::is_none")]
    pub database_name: Option<String>,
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
    pub seed: Option<Box<models::MysqlSeedSpec>>,
        #[serde(rename = "timeoutSeconds")]
    pub timeout_seconds: i32,
        #[serde(rename = "version", skip_serializing_if = "Option::is_none")]
    pub version: Option<String>,
}

impl MysqlSlotSpec {
    pub fn new(caller_app: String, caller_run: String, timeout_seconds: i32) -> MysqlSlotSpec {
        MysqlSlotSpec {
            caller_app,
            caller_run,
            category: None,
            create_schema_privilege: None,
            database_name: None,
            pool: None,
            precreate_resource: None,
            requested_credentials: None,
            seed: None,
            timeout_seconds,
            version: None,
        }
    }
}
