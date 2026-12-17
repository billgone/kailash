  # noqa: E501

from __future__ import annotations
import pprint
import re  # noqa: F401
import json

from datetime import datetime
from pydantic import BaseModel, ConfigDict, Field, StrictBool, StrictInt, StrictStr
from typing import Any, ClassVar, Dict, List, Optional
from typing import Optional, Set
from typing_extensions import Self
from pydantic_core import to_jsonable_python

class TenantResponse(BaseModel):
     # noqa: E501
    created_at: Optional[datetime] = Field(default=None, alias="createdAt")
    provider_fallback: Optional[StrictBool] = Field(default=None, alias="providerFallback")
    provider_slot_quota: Optional[StrictInt] = Field(default=None, alias="providerSlotQuota")
    site_priority: Optional[List[StrictStr]] = Field(default=None, alias="sitePriority")
    tenant_id: Optional[StrictStr] = Field(default=None, alias="tenantId")
    updated_at: Optional[datetime] = Field(default=None, alias="updatedAt")
    __properties: ClassVar[List[str]] = ["createdAt", "providerFallback", "providerSlotQuota", "sitePriority", "tenantId", "updatedAt"]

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
            "createdAt": obj.get("createdAt"),
            "providerFallback": obj.get("providerFallback"),
            "providerSlotQuota": obj.get("providerSlotQuota"),
            "sitePriority": obj.get("sitePriority"),
            "tenantId": obj.get("tenantId"),
            "updatedAt": obj.get("updatedAt")
        })
        return _obj
