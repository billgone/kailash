use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct EsTemplateDeclaration {
    #[serde(rename = "body", skip_serializing_if = "Option::is_none")]
    pub body: Option<String>,
    #[serde(rename = "name", skip_serializing_if = "Option::is_none")]
    pub name: Option<String>,
}

impl EsTemplateDeclaration {
        pub fn new() -> EsTemplateDeclaration {
        EsTemplateDeclaration {
            body: None,
            name: None,
        }
    }
}
