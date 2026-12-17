  # noqa: E501

from __future__ import annotations
import pprint
import re  # noqa: F401
import json

from datetime import datetime
from pydantic import BaseModel, ConfigDict, Field, StrictInt, StrictStr
from typing import Any, ClassVar, Dict, List, Optional
from kailash_client.generated.models.json_node import JsonNode
from typing import Optional, Set
from typing_extensions import Self
from pydantic_core import to_jsonable_python

class SlotStatsSample(BaseModel):
     # noqa: E501
    agent_id: Optional[StrictStr] = Field(default=None, alias="agentId")
    category: Optional[StrictStr] = None
    doc_count: Optional[StrictInt] = Field(default=None, alias="docCount")
    extra: Optional[JsonNode] = None
    owner: Optional[StrictStr] = None
    sampled_at: Optional[datetime] = Field(default=None, alias="sampledAt")
    size_bytes: Optional[StrictStr] = Field(default=None, alias="sizeBytes")
    slot_id: Optional[StrictStr] = Field(default=None, alias="slotId")
    tenant_id: Optional[StrictStr] = Field(default=None, alias="tenantId")
    __properties: ClassVar[List[str]] = ["agentId", "category", "docCount", "extra", "owner", "sampledAt", "sizeBytes", "slotId", "tenantId"]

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

        if self.extra:
            _dict['extra'] = self.extra.to_dict()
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
            "docCount": obj.get("docCount"),
            "extra": JsonNode.from_dict(obj["extra"]) if obj.get("extra") is not None else None,
            "owner": obj.get("owner"),
            "sampledAt": obj.get("sampledAt"),
            "sizeBytes": obj.get("sizeBytes"),
            "slotId": obj.get("slotId"),
            "tenantId": obj.get("tenantId")
        })
        return _obj
