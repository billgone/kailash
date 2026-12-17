  # noqa: E501

from __future__ import annotations
import pprint
import re  # noqa: F401
import json

from datetime import datetime
from pydantic import BaseModel, ConfigDict, Field, StrictStr, field_validator
from typing import Any, ClassVar, Dict, List, Optional
from kailash_client.generated.models.audit_stats_group import AuditStatsGroup
from typing import Optional, Set
from typing_extensions import Self
from pydantic_core import to_jsonable_python

class AuditStatsResult(BaseModel):
     # noqa: E501
    var_from: Optional[datetime] = Field(default=None, alias="from")
    granularity: Optional[StrictStr] = None
    group_by: Optional[StrictStr] = Field(default=None, alias="groupBy")
    groups: Optional[List[AuditStatsGroup]] = None
    to: Optional[datetime] = None
    __properties: ClassVar[List[str]] = ["from", "granularity", "groupBy", "groups", "to"]

    @field_validator('granularity')
    def granularity_validate_enum(cls, value):

        if value is None:
            return value

        if value not in set(['HOUR', 'DAY']):
            raise ValueError("must be one of enum values ('HOUR', 'DAY')")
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

        _items = []
        if self.groups:
            for _item_groups in self.groups:
                if _item_groups:
                    _items.append(_item_groups.to_dict())
            _dict['groups'] = _items
        return _dict

    @classmethod
    def from_dict(cls, obj: Optional[Dict[str, Any]]) -> Optional[Self]:

        if obj is None:
            return None

        if not isinstance(obj, dict):
            return cls.model_validate(obj)

        _obj = cls.model_validate({
            "from": obj.get("from"),
            "granularity": obj.get("granularity"),
            "groupBy": obj.get("groupBy"),
            "groups": [AuditStatsGroup.from_dict(_item) for _item in obj["groups"]] if obj.get("groups") is not None else None,
            "to": obj.get("to")
        })
        return _obj
