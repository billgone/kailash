  # noqa: E501

from __future__ import annotations
import pprint
import re  # noqa: F401
import json

from pydantic import BaseModel, ConfigDict, Field, StrictStr, field_validator
from typing import Any, ClassVar, Dict, List, Optional
from typing_extensions import Annotated
from kailash_client.generated.models.slot_spec import SlotSpec
from typing import Optional, Set
from typing_extensions import Self
from pydantic_core import to_jsonable_python

class AcquireRequest(BaseModel):
     # noqa: E501
    client_id: Optional[Annotated[str, Field(min_length=0, strict=True, max_length=128)]] = Field(default=None, alias="clientId")
    idempotency_key: Optional[Annotated[str, Field(min_length=1, strict=True, max_length=128)]] = Field(default=None, alias="idempotencyKey")
    snapshot_id: Optional[StrictStr] = Field(default=None, alias="snapshotId")
    spec: SlotSpec
    when_full: Optional[StrictStr] = Field(default=None, alias="whenFull")
    __properties: ClassVar[List[str]] = ["clientId", "idempotencyKey", "snapshotId", "spec", "whenFull"]

    @field_validator('client_id')
    def client_id_validate_regular_expression(cls, value):

        if value is None:
            return value

        if not isinstance(value, str):
            value = str(value)

        if not re.fullmatch(r"[\x20-\x7E]*", value):
            raise ValueError(r"must validate the regular expression /[\x20-\x7E]*/")
        return value

    @field_validator('idempotency_key')
    def idempotency_key_validate_regular_expression(cls, value):

        if value is None:
            return value

        if not isinstance(value, str):
            value = str(value)

        if not re.fullmatch(r"[\x20-\x7E]*", value):
            raise ValueError(r"must validate the regular expression /[\x20-\x7E]*/")
        return value

    @field_validator('when_full')
    def when_full_validate_enum(cls, value):

        if value is None:
            return value

        if value not in set(['FAIL_FAST', 'WAIT']):
            raise ValueError("must be one of enum values ('FAIL_FAST', 'WAIT')")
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

        if self.spec:
            _dict['spec'] = self.spec.to_dict()
        return _dict

    @classmethod
    def from_dict(cls, obj: Optional[Dict[str, Any]]) -> Optional[Self]:

        if obj is None:
            return None

        if not isinstance(obj, dict):
            return cls.model_validate(obj)

        _obj = cls.model_validate({
            "clientId": obj.get("clientId"),
            "idempotencyKey": obj.get("idempotencyKey"),
            "snapshotId": obj.get("snapshotId"),
            "spec": SlotSpec.from_dict(obj["spec"]) if obj.get("spec") is not None else None,
            "whenFull": obj.get("whenFull")
        })
        return _obj
