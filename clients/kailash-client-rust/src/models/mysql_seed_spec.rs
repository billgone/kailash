use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct MysqlSeedSpec {
    #[serde(rename = "category", skip_serializing_if = "Option::is_none")]
    pub category: Option<String>,
        #[serde(rename = "seedSql", skip_serializing_if = "Option::is_none")]
    pub seed_sql: Option<Vec<String>>,
}

impl MysqlSeedSpec {
    pub fn new() -> MysqlSeedSpec {
        MysqlSeedSpec {
            category: None,
            seed_sql: None,
        }
    }
}
