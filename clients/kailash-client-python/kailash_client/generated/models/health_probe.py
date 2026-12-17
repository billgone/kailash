  # noqa: E501

from __future__ import annotations
import pprint
import re  # noqa: F401
import json

from datetime import datetime
from pydantic import BaseModel, ConfigDict, Field, StrictStr, field_validator
from typing import Any, ClassVar, Dict, List, Optional
from typing import Optional, Set
from typing_extensions import Self
from pydantic_core import to_jsonable_python

class HealthProbe(BaseModel):
     # noqa: E501
    health_detail: Optional[StrictStr] = Field(default=None, alias="healthDetail")
    probed_at: Optional[datetime] = Field(default=None, alias="probedAt")
    slot_id: Optional[StrictStr] = Field(default=None, alias="slotId")
    status: Optional[StrictStr] = None
    __properties: ClassVar[List[str]] = ["healthDetail", "probedAt", "slotId", "status"]

    @field_validator('status')
    def status_validate_enum(cls, value):

        if value is None:
            return value

        if value not in set(['ALLOCATING', 'ALLOCATED', 'PROVISIONING', 'PROVISIONED', 'FAILED', 'RELEASING', 'SNAPSHOTTING', 'RESTORING']):
            raise ValueError("must be one of enum values ('ALLOCATING', 'ALLOCATED', 'PROVISIONING', 'PROVISIONED', 'FAILED', 'RELEASING', 'SNAPSHOTTING', 'RESTORING')")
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
            "healthDetail": obj.get("healthDetail"),
            "probedAt": obj.get("probedAt"),
            "slotId": obj.get("slotId"),
            "status": obj.get("status")
        })
        return _obj
