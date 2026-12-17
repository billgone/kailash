  # noqa: E501

from __future__ import annotations
import pprint
import re  # noqa: F401
import json

from pydantic import BaseModel, ConfigDict, Field, StrictBool, StrictInt, StrictStr
from typing import Any, ClassVar, Dict, List, Optional
from kailash_client.generated.models.gauge_field_doc import GaugeFieldDoc
from kailash_client.generated.models.spec_field_doc import SpecFieldDoc
from typing import Optional, Set
from typing_extensions import Self
from pydantic_core import to_jsonable_python

class CategoryDetail(BaseModel):
     # noqa: E501
    category: Optional[StrictStr] = None
    description: Optional[StrictStr] = None
    enabled: Optional[StrictBool] = None
    gauge_fields: Optional[List[GaugeFieldDoc]] = Field(default=None, alias="gaugeFields")
    healthy_count: Optional[StrictInt] = Field(default=None, alias="healthyCount")
    instance_count: Optional[StrictInt] = Field(default=None, alias="instanceCount")
    sdk_version: Optional[StrictStr] = Field(default=None, alias="sdkVersion")
    seed_fields: Optional[List[SpecFieldDoc]] = Field(default=None, alias="seedFields")
    spec_fields: Optional[List[SpecFieldDoc]] = Field(default=None, alias="specFields")
    spec_type: Optional[StrictStr] = Field(default=None, alias="specType")
    supported_versions: Optional[List[StrictStr]] = Field(default=None, alias="supportedVersions")
    total_capacity: Optional[StrictInt] = Field(default=None, alias="totalCapacity")
    total_used: Optional[StrictInt] = Field(default=None, alias="totalUsed")
    usage: Optional[StrictStr] = None
    __properties: ClassVar[List[str]] = ["category", "description", "enabled", "gaugeFields", "healthyCount", "instanceCount", "sdkVersion", "seedFields", "specFields", "specType", "supportedVersions", "totalCapacity", "totalUsed", "usage"]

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

        _items = []
        if self.gauge_fields:
            for _item_gauge_fields in self.gauge_fields:
                if _item_gauge_fields:
                    _items.append(_item_gauge_fields.to_dict())
            _dict['gaugeFields'] = _items

        _items = []
        if self.seed_fields:
            for _item_seed_fields in self.seed_fields:
                if _item_seed_fields:
                    _items.append(_item_seed_fields.to_dict())
            _dict['seedFields'] = _items

        _items = []
        if self.spec_fields:
            for _item_spec_fields in self.spec_fields:
                if _item_spec_fields:
                    _items.append(_item_spec_fields.to_dict())
            _dict['specFields'] = _items
        return _dict

    @classmethod
    def from_dict(cls, obj: Optional[Dict[str, Any]]) -> Optional[Self]:

        if obj is None:
            return None

        if not isinstance(obj, dict):
            return cls.model_validate(obj)

        _obj = cls.model_validate({
            "category": obj.get("category"),
            "description": obj.get("description"),
            "enabled": obj.get("enabled"),
            "gaugeFields": [GaugeFieldDoc.from_dict(_item) for _item in obj["gaugeFields"]] if obj.get("gaugeFields") is not None else None,
            "healthyCount": obj.get("healthyCount"),
            "instanceCount": obj.get("instanceCount"),
            "sdkVersion": obj.get("sdkVersion"),
            "seedFields": [SpecFieldDoc.from_dict(_item) for _item in obj["seedFields"]] if obj.get("seedFields") is not None else None,
            "specFields": [SpecFieldDoc.from_dict(_item) for _item in obj["specFields"]] if obj.get("specFields") is not None else None,
            "specType": obj.get("specType"),
            "supportedVersions": obj.get("supportedVersions"),
            "totalCapacity": obj.get("totalCapacity"),
            "totalUsed": obj.get("totalUsed"),
            "usage": obj.get("usage")
        })
        return _obj
