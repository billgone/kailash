  # noqa: E501

from __future__ import annotations
import pprint
import re  # noqa: F401
import json

from pydantic import BaseModel, ConfigDict, Field, StrictBool, StrictInt, StrictStr
from typing import Any, ClassVar, Dict, List, Optional
from typing_extensions import Annotated
from kailash_client.generated.models.es_seed_spec import EsSeedSpec
from kailash_client.generated.models.es_template_declaration import EsTemplateDeclaration
from kailash_client.generated.models.json_node import JsonNode
from kailash_client.generated.models.pool_spec import PoolSpec
from kailash_client.generated.models.slot_credentials import SlotCredentials
from typing import Optional, Set
from typing_extensions import Self
from pydantic_core import to_jsonable_python

class EsSlotSpec(BaseModel):
     # noqa: E501
    caller_app: Annotated[str, Field(min_length=0, strict=True, max_length=64)] = Field(description="Required caller application id (max 64 chars) - which suite is using the slot, e.g. qc-e2e / code-it; audit attribution dimension.", alias="callerApp")
    caller_run: Annotated[str, Field(min_length=0, strict=True, max_length=64)] = Field(description="Required caller run id (max 64 chars) - which run of the suite is using the slot (pytest run / mvn IT / CI run); audit attribution dimension.", alias="callerRun")
    category: Optional[StrictStr] = 'elasticsearch'
    index_config: Optional[JsonNode] = Field(default=None, alias="indexConfig")
    index_suffix: Optional[StrictStr] = Field(default=None, description="Index name suffix (full name = kg-<8hex>-<suffix>). Null = namespace-only slot: no index created, resourceName returns the bare prefix. Naming and materialization are orthogonal (see precreateResource).", alias="indexSuffix")
    pool: Optional[PoolSpec] = None
    precreate_resource: Optional[StrictBool] = Field(default=None, description="Whether the driver materializes the primary resource at acquire. Tri-state Boolean: null = driver default (per-driver, documented in each plugin README); explicit true/false = consumer override, unsupported values fail fast with 400.", alias="precreateResource")
    requested_credentials: Optional[SlotCredentials] = Field(default=None, alias="requestedCredentials")
    seed: Optional[EsSeedSpec] = None
    templates: Optional[List[EsTemplateDeclaration]] = Field(default=None, description="Declarative index templates installed by kailash (admin) on behalf of the slot. Each name is a suffix (final name = kg-<group-hex>-<name>); each body's index_patterns must start with the slot group prefix. The group hex is derived randomly at acquire time, so a body may contain the literal placeholder {GROUP_PREFIX} anywhere - the driver replaces it with the real group prefix before validation and installs the replaced body (a body without the placeholder must start its index_patterns literally with kg-<group-hex>-). Null/empty = no templates.")
    timeout_seconds: StrictInt = Field(description="Required slot TTL in seconds (min 1; capped by kailash.slot.max-timeout, default 1h). The slot is reclaimed automatically when its deadline expires.", alias="timeoutSeconds")
    version: Optional[StrictStr] = Field(default=None, description="Optional resource version (null = plugin default), e.g. \"8.4\" for mysql. Validated against the driver's supportedVersions() and used as a placement filter on matching healthy instances.")
    __properties: ClassVar[List[str]] = ["callerApp", "callerRun", "category", "indexConfig", "indexSuffix", "pool", "precreateResource", "requestedCredentials", "seed", "templates", "timeoutSeconds", "version"]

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

        if self.index_config:
            _dict['indexConfig'] = self.index_config.to_dict()

        if self.pool:
            _dict['pool'] = self.pool.to_dict()

        if self.requested_credentials:
            _dict['requestedCredentials'] = self.requested_credentials.to_dict()

        if self.seed:
            _dict['seed'] = self.seed.to_dict()

        _items = []
        if self.templates:
            for _item_templates in self.templates:
                if _item_templates:
                    _items.append(_item_templates.to_dict())
            _dict['templates'] = _items
        return _dict

    @classmethod
    def from_dict(cls, obj: Optional[Dict[str, Any]]) -> Optional[Self]:

        if obj is None:
            return None

        if not isinstance(obj, dict):
            return cls.model_validate(obj)

        _obj = cls.model_validate({
            "callerApp": obj.get("callerApp"),
            "callerRun": obj.get("callerRun"),
            "category": obj.get("category") if obj.get("category") is not None else 'elasticsearch',
            "indexConfig": JsonNode.from_dict(obj["indexConfig"]) if obj.get("indexConfig") is not None else None,
            "indexSuffix": obj.get("indexSuffix"),
            "pool": PoolSpec.from_dict(obj["pool"]) if obj.get("pool") is not None else None,
            "precreateResource": obj.get("precreateResource"),
            "requestedCredentials": SlotCredentials.from_dict(obj["requestedCredentials"]) if obj.get("requestedCredentials") is not None else None,
            "seed": EsSeedSpec.from_dict(obj["seed"]) if obj.get("seed") is not None else None,
            "templates": [EsTemplateDeclaration.from_dict(_item) for _item in obj["templates"]] if obj.get("templates") is not None else None,
            "timeoutSeconds": obj.get("timeoutSeconds"),
            "version": obj.get("version")
        })
        return _obj
