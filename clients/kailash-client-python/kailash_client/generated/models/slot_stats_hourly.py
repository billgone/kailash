  # noqa: E501

from __future__ import annotations
import pprint
import re  # noqa: F401
import json

from datetime import datetime
from pydantic import BaseModel, ConfigDict, Field, StrictInt, StrictStr
from typing import Any, ClassVar, Dict, List, Optional
from typing import Optional, Set
from typing_extensions import Self
from pydantic_core import to_jsonable_python

class SlotStatsHourly(BaseModel):
     # noqa: E501
    agent_id: Optional[StrictStr] = Field(default=None, alias="agentId")
    category: Optional[StrictStr] = None
    doc_count_last_sum: Optional[StrictInt] = Field(default=None, alias="docCountLastSum")
    doc_count_max: Optional[StrictInt] = Field(default=None, alias="docCountMax")
    hour_bucket: Optional[datetime] = Field(default=None, alias="hourBucket")
    owner: Optional[StrictStr] = None
    sample_count: Optional[StrictInt] = Field(default=None, alias="sampleCount")
    slot_count: Optional[StrictInt] = Field(default=None, alias="slotCount")
    tenant_id: Optional[StrictStr] = Field(default=None, alias="tenantId")
    __properties: ClassVar[List[str]] = ["agentId", "category", "docCountLastSum", "docCountMax", "hourBucket", "owner", "sampleCount", "slotCount", "tenantId"]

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
            "agentId": obj.get("agentId"),
            "category": obj.get("category"),
            "docCountLastSum": obj.get("docCountLastSum"),
            "docCountMax": obj.get("docCountMax"),
            "hourBucket": obj.get("hourBucket"),
            "owner": obj.get("owner"),
            "sampleCount": obj.get("sampleCount"),
            "slotCount": obj.get("slotCount"),
            "tenantId": obj.get("tenantId")
        })
        return _obj
