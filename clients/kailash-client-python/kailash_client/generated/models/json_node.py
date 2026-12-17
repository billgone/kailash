  # noqa: E501

from __future__ import annotations
import pprint
import re  # noqa: F401
import json

from pydantic import BaseModel, ConfigDict, Field, StrictBool, StrictStr, field_validator
from typing import Any, ClassVar, Dict, List, Optional
from typing import Optional, Set
from typing_extensions import Self
from pydantic_core import to_jsonable_python

class JsonNode(BaseModel):
     # noqa: E501
    array: Optional[StrictBool] = None
    big_decimal: Optional[StrictBool] = Field(default=None, alias="bigDecimal")
    big_integer: Optional[StrictBool] = Field(default=None, alias="bigInteger")
    binary: Optional[StrictBool] = None
    boolean: Optional[StrictBool] = None
    container: Optional[StrictBool] = None
    double: Optional[StrictBool] = None
    embedded_value: Optional[StrictBool] = Field(default=None, alias="embeddedValue")
    empty: Optional[StrictBool] = None
    var_float: Optional[StrictBool] = Field(default=None, alias="float")
    floating_point_number: Optional[StrictBool] = Field(default=None, alias="floatingPointNumber")
    int: Optional[StrictBool] = None
    integral_number: Optional[StrictBool] = Field(default=None, alias="integralNumber")
    long: Optional[StrictBool] = None
    missing_node: Optional[StrictBool] = Field(default=None, alias="missingNode")
    node_type: Optional[StrictStr] = Field(default=None, alias="nodeType")
    null: Optional[StrictBool] = None
    number: Optional[StrictBool] = None
    object: Optional[StrictBool] = None
    pojo: Optional[StrictBool] = None
    short: Optional[StrictBool] = None
    string: Optional[StrictBool] = None
    textual: Optional[StrictBool] = None
    value_node: Optional[StrictBool] = Field(default=None, alias="valueNode")
    __properties: ClassVar[List[str]] = ["array", "bigDecimal", "bigInteger", "binary", "boolean", "container", "double", "embeddedValue", "empty", "float", "floatingPointNumber", "int", "integralNumber", "long", "missingNode", "nodeType", "null", "number", "object", "pojo", "short", "string", "textual", "valueNode"]

    @field_validator('node_type')
    def node_type_validate_enum(cls, value):

        if value is None:
            return value

        if value not in set(['ARRAY', 'BINARY', 'BOOLEAN', 'MISSING', 'NULL', 'NUMBER', 'OBJECT', 'POJO', 'STRING']):
            raise ValueError("must be one of enum values ('ARRAY', 'BINARY', 'BOOLEAN', 'MISSING', 'NULL', 'NUMBER', 'OBJECT', 'POJO', 'STRING')")
        return value

    model_config = ConfigDict(
        validate_by_name=True,
        validate_by_alias=True,
        validate_assignment=True,
        protected_namespaces=(),
    )

    def to_str(self) -> str:

        return pprint.pformat(self.model_dump(by_alias=True))

    def to_json(self) -> str:

        return json.dumps(to_jsonable_python(self.to_dict()))

    @classmethod
    def from_json(cls, json_str: str) -> Optional[Self]:

        return cls.from_dict(json.loads(json_str))

    def to_dict(self) -> Dict[str, Any]:

        excluded_fields: Set[str] = set([
        ])

        _dict = self.model_dump(
            by_alias=True,
            exclude=excluded_fields,
            exclude_none=True,
        )
        return _dict

    @classmethod
    def from_dict(cls, obj: Optional[Dict[str, Any]]) -> Optional[Self]:

        if obj is None:
            return None

        if not isinstance(obj, dict):
            return cls.model_validate(obj)

        _obj = cls.model_validate({
            "array": obj.get("array"),
            "bigDecimal": obj.get("bigDecimal"),
            "bigInteger": obj.get("bigInteger"),
            "binary": obj.get("binary"),
            "boolean": obj.get("boolean"),
            "container": obj.get("container"),
            "double": obj.get("double"),
            "embeddedValue": obj.get("embeddedValue"),
            "empty": obj.get("empty"),
            "float": obj.get("float"),
            "floatingPointNumber": obj.get("floatingPointNumber"),
            "int": obj.get("int"),
            "integralNumber": obj.get("integralNumber"),
            "long": obj.get("long"),
            "missingNode": obj.get("missingNode"),
            "nodeType": obj.get("nodeType"),
            "null": obj.get("null"),
            "number": obj.get("number"),
            "object": obj.get("object"),
            "pojo": obj.get("pojo"),
            "short": obj.get("short"),
            "string": obj.get("string"),
            "textual": obj.get("textual"),
            "valueNode": obj.get("valueNode")
        })
        return _obj
