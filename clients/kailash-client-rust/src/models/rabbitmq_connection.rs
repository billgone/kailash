use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct RabbitmqConnection {
    #[serde(rename = "category", skip_serializing_if = "Option::is_none")]
    pub category: Option<String>,
        #[serde(rename = "host", skip_serializing_if = "Option::is_none")]
    pub host: Option<String>,
        #[serde(rename = "managementUrl", skip_serializing_if = "Option::is_none")]
    pub management_url: Option<String>,
        #[serde(rename = "port", skip_serializing_if = "Option::is_none")]
    pub port: Option<i32>,
        #[serde(rename = "scheme", skip_serializing_if = "Option::is_none")]
    pub scheme: Option<String>,
        #[serde(rename = "vhost", skip_serializing_if = "Option::is_none")]
    pub vhost: Option<String>,
}

impl RabbitmqConnection {
    pub fn new() -> RabbitmqConnection {
        RabbitmqConnection {
            category: None,
            host: None,
            management_url: None,
            port: None,
            scheme: None,
            vhost: None,
        }
    }
}
