  # noqa: E501

from __future__ import annotations
import pprint
import re  # noqa: F401
import json

from pydantic import BaseModel, ConfigDict, Field, field_validator
from typing import Any, ClassVar, Dict, List, Optional
from typing_extensions import Annotated
from typing import Optional, Set
from typing_extensions import Self
from pydantic_core import to_jsonable_python

class CreateUserRequest(BaseModel):
     # noqa: E501
    agent_pool: Optional[Annotated[str, Field(min_length=0, strict=True, max_length=16)]] = Field(default=None, alias="agentPool")
    nick_name: Annotated[str, Field(min_length=1, strict=True)] = Field(alias="nickName")
    password: Annotated[str, Field(min_length=8, strict=True, max_length=2147483647)]
    role: Annotated[str, Field(min_length=1, strict=True)]
    tenant_id: Optional[Annotated[str, Field(min_length=0, strict=True, max_length=64)]] = Field(default=None, alias="tenantId")
    username: Annotated[str, Field(min_length=0, strict=True, max_length=64)]
    __properties: ClassVar[List[str]] = ["agentPool", "nickName", "password", "role", "tenantId", "username"]

    @field_validator('username')
    def username_validate_regular_expression(cls, value):

        if not isinstance(value, str):
            value = str(value)

        if not re.fullmatch(r"[A-Za-z0-9_.@-]+", value):
            raise ValueError(r"must validate the regular expression /[A-Za-z0-9_.@-]+/")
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
            "agentPool": obj.get("agentPool"),
            "nickName": obj.get("nickName"),
            "password": obj.get("password"),
            "role": obj.get("role"),
            "tenantId": obj.get("tenantId"),
            "username": obj.get("username")
        })
        return _obj
