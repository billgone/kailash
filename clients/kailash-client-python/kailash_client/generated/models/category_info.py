  # noqa: E501

from __future__ import annotations
import pprint
import re  # noqa: F401
import json

from pydantic import BaseModel, ConfigDict, Field, StrictBool, StrictInt, StrictStr
from typing import Any, ClassVar, Dict, List, Optional
from typing import Optional, Set
from typing_extensions import Self
from pydantic_core import to_jsonable_python

class CategoryInfo(BaseModel):
     # noqa: E501
    category: Optional[StrictStr] = None
    enabled: Optional[StrictBool] = None
    healthy_count: Optional[StrictInt] = Field(default=None, alias="healthyCount")
    instance_count: Optional[StrictInt] = Field(default=None, alias="instanceCount")
    sdk_version: Optional[StrictStr] = Field(default=None, alias="sdkVersion")
    spec_type: Optional[StrictStr] = Field(default=None, alias="specType")
    supported_versions: Optional[List[StrictStr]] = Field(default=None, alias="supportedVersions")
    total_capacity: Optional[StrictInt] = Field(default=None, alias="totalCapacity")
    total_used: Optional[StrictInt] = Field(default=None, alias="totalUsed")
    __properties: ClassVar[List[str]] = ["category", "enabled", "healthyCount", "instanceCount", "sdkVersion", "specType", "supportedVersions", "totalCapacity", "totalUsed"]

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
            "category": obj.get("category"),
            "enabled": obj.get("enabled"),
            "healthyCount": obj.get("healthyCount"),
            "instanceCount": obj.get("instanceCount"),
            "sdkVersion": obj.get("sdkVersion"),
            "specType": obj.get("specType"),
            "supportedVersions": obj.get("supportedVersions"),
            "totalCapacity": obj.get("totalCapacity"),
            "totalUsed": obj.get("totalUsed")
        })
        return _obj
