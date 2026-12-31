use crate::models;
use serde::{Deserialize, Serialize};

#[derive(Clone, Default, Debug, PartialEq, Serialize, Deserialize)]
pub struct JsonNode {
    #[serde(rename = "array", skip_serializing_if = "Option::is_none")]
    pub array: Option<bool>,
    #[serde(rename = "bigDecimal", skip_serializing_if = "Option::is_none")]
    pub big_decimal: Option<bool>,
    #[serde(rename = "bigInteger", skip_serializing_if = "Option::is_none")]
    pub big_integer: Option<bool>,
    #[serde(rename = "binary", skip_serializing_if = "Option::is_none")]
    pub binary: Option<bool>,
    #[serde(rename = "boolean", skip_serializing_if = "Option::is_none")]
    pub boolean: Option<bool>,
    #[serde(rename = "container", skip_serializing_if = "Option::is_none")]
    pub container: Option<bool>,
    #[serde(rename = "double", skip_serializing_if = "Option::is_none")]
    pub double: Option<bool>,
    #[serde(rename = "embeddedValue", skip_serializing_if = "Option::is_none")]
    pub embedded_value: Option<bool>,
    #[serde(rename = "empty", skip_serializing_if = "Option::is_none")]
    pub empty: Option<bool>,
    #[serde(rename = "float", skip_serializing_if = "Option::is_none")]
    pub float: Option<bool>,
    #[serde(
        rename = "floatingPointNumber",
        skip_serializing_if = "Option::is_none"
    )]
    pub floating_point_number: Option<bool>,
    #[serde(rename = "int", skip_serializing_if = "Option::is_none")]
    pub int: Option<bool>,
    #[serde(rename = "integralNumber", skip_serializing_if = "Option::is_none")]
    pub integral_number: Option<bool>,
    #[serde(rename = "long", skip_serializing_if = "Option::is_none")]
    pub long: Option<bool>,
    #[serde(rename = "missingNode", skip_serializing_if = "Option::is_none")]
    pub missing_node: Option<bool>,
    #[serde(rename = "nodeType", skip_serializing_if = "Option::is_none")]
    pub node_type: Option<NodeType>,
    #[serde(rename = "null", skip_serializing_if = "Option::is_none")]
    pub null: Option<bool>,
    #[serde(rename = "number", skip_serializing_if = "Option::is_none")]
    pub number: Option<bool>,
    #[serde(rename = "object", skip_serializing_if = "Option::is_none")]
    pub object: Option<bool>,
    #[serde(rename = "pojo", skip_serializing_if = "Option::is_none")]
    pub pojo: Option<bool>,
    #[serde(rename = "short", skip_serializing_if = "Option::is_none")]
    pub short: Option<bool>,
    #[serde(rename = "string", skip_serializing_if = "Option::is_none")]
    pub string: Option<bool>,
    #[serde(rename = "textual", skip_serializing_if = "Option::is_none")]
    pub textual: Option<bool>,
    #[serde(rename = "valueNode", skip_serializing_if = "Option::is_none")]
    pub value_node: Option<bool>,
}

impl JsonNode {
    pub fn new() -> JsonNode {
        JsonNode {
            array: None,
            big_decimal: None,
            big_integer: None,
            binary: None,
            boolean: None,
            container: None,
            double: None,
            embedded_value: None,
            empty: None,
            float: None,
            floating_point_number: None,
            int: None,
            integral_number: None,
            long: None,
            missing_node: None,
            node_type: None,
            null: None,
            number: None,
            object: None,
            pojo: None,
            short: None,
            string: None,
            textual: None,
            value_node: None,
        }
    }
}
#[derive(Clone, Copy, Debug, Eq, PartialEq, Ord, PartialOrd, Hash, Serialize, Deserialize)]
pub enum NodeType {
    #[serde(rename = "ARRAY")]
    Array,
    #[serde(rename = "BINARY")]
    Binary,
    #[serde(rename = "BOOLEAN")]
    Boolean,
    #[serde(rename = "MISSING")]
    Missing,
    #[serde(rename = "NULL")]
    Null,
    #[serde(rename = "NUMBER")]
    Number,
    #[serde(rename = "OBJECT")]
    Object,
    #[serde(rename = "POJO")]
    Pojo,
    #[serde(rename = "STRING")]
    String,
}

impl Default for NodeType {
    fn default() -> NodeType {
        Self::Array
    }
}
