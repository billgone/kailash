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

class InstanceDescriptor(BaseModel):
     # noqa: E501
    active_slots: Optional[StrictInt] = Field(default=None, alias="activeSlots")
    agent_id: Optional[StrictStr] = Field(default=None, alias="agentId")
    capacity: Optional[StrictInt] = None
    category: Optional[StrictStr] = None
    endpoint: Optional[StrictStr] = None
    gauges: Optional[Dict[str, StrictInt]] = None
    healthy: Optional[StrictBool] = None
    last_probe_detail: Optional[StrictStr] = Field(default=None, alias="lastProbeDetail")
    last_probed_at: Optional[datetime] = Field(default=None, alias="lastProbedAt")
    management_url: Optional[StrictStr] = Field(default=None, alias="managementUrl")
    name: Optional[StrictStr] = None
    site: Optional[StrictStr] = None
    tenant_id: Optional[StrictStr] = Field(default=None, alias="tenantId")
    version: Optional[StrictStr] = None
    __properties: ClassVar[List[str]] = ["activeSlots", "agentId", "capacity", "category", "endpoint", "gauges", "healthy", "lastProbeDetail", "lastProbedAt", "managementUrl", "name", "site", "tenantId", "version"]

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
            "activeSlots": obj.get("activeSlots"),
            "agentId": obj.get("agentId"),
            "capacity": obj.get("capacity"),
            "category": obj.get("category"),
            "endpoint": obj.get("endpoint"),
            "gauges": obj.get("gauges"),
            "healthy": obj.get("healthy"),
            "lastProbeDetail": obj.get("lastProbeDetail"),
            "lastProbedAt": obj.get("lastProbedAt"),
            "managementUrl": obj.get("managementUrl"),
            "name": obj.get("name"),
            "site": obj.get("site"),
            "tenantId": obj.get("tenantId"),
            "version": obj.get("version")
        })
        return _obj
