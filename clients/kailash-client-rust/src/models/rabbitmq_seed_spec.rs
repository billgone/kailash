use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct RabbitmqSeedSpec {
        #[serde(rename = "bindings", skip_serializing_if = "Option::is_none")]
    pub bindings: Option<Vec<models::BindingDecl>>,
    #[serde(rename = "category", skip_serializing_if = "Option::is_none")]
    pub category: Option<String>,
        #[serde(rename = "exchanges", skip_serializing_if = "Option::is_none")]
    pub exchanges: Option<Vec<models::ExchangeDecl>>,
        #[serde(rename = "queues", skip_serializing_if = "Option::is_none")]
    pub queues: Option<Vec<models::QueueDecl>>,
}

impl RabbitmqSeedSpec {
    pub fn new() -> RabbitmqSeedSpec {
        RabbitmqSeedSpec {
            bindings: None,
            category: None,
            exchanges: None,
            queues: None,
        }
    }
}
