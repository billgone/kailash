  # noqa: E501

from __future__ import annotations
import pprint
import re  # noqa: F401
import json

from pydantic import BaseModel, ConfigDict, Field, StrictBool, StrictInt, StrictStr
from typing import Any, ClassVar, Dict, List, Optional
from typing_extensions import Annotated
from kailash_client.generated.models.pg_seed_spec import PgSeedSpec
from kailash_client.generated.models.pool_spec import PoolSpec
from kailash_client.generated.models.slot_credentials import SlotCredentials
from typing import Optional, Set
from typing_extensions import Self
from pydantic_core import to_jsonable_python

class PgSlotSpec(BaseModel):
     # noqa: E501
    caller_app: Annotated[str, Field(min_length=0, strict=True, max_length=64)] = Field(description="Required caller application id (max 64 chars) - which suite is using the slot, e.g. qc-e2e / code-it; audit attribution dimension.", alias="callerApp")
    caller_run: Annotated[str, Field(min_length=0, strict=True, max_length=64)] = Field(description="Required caller run id (max 64 chars) - which run of the suite is using the slot (pytest run / mvn IT / CI run); audit attribution dimension.", alias="callerRun")
    category: Optional[StrictStr] = 'postgresql'
    create_schema_privilege: Optional[StrictBool] = Field(default=None, description="Tri-state: true grants database-level CREATE (GRANT CREATE ON DATABASE) so the slot role can create its own schemas; default not granted (least privilege).", alias="createSchemaPrivilege")
    pool: Optional[PoolSpec] = None
    precreate_resource: Optional[StrictBool] = Field(default=None, description="Whether the driver materializes the primary resource at acquire. Tri-state Boolean: null = driver default (per-driver, documented in each plugin README); explicit true/false = consumer override, unsupported values fail fast with 400.", alias="precreateResource")
    requested_credentials: Optional[SlotCredentials] = Field(default=None, alias="requestedCredentials")
    schema_suffix: Annotated[str, Field(min_length=1, strict=True)] = Field(description="Required schema name suffix; the driver derives the full schema name kg_<8hex>_<suffix> (underscore variant - PG unquoted identifiers exclude hyphens).", alias="schemaSuffix")
    seed: Optional[PgSeedSpec] = None
    timeout_seconds: StrictInt = Field(description="Required slot TTL in seconds (min 1; capped by kailash.slot.max-timeout, default 1h). The slot is reclaimed automatically when its deadline expires.", alias="timeoutSeconds")
    version: Optional[StrictStr] = Field(default=None, description="Optional resource version (null = plugin default), e.g. \"8.4\" for mysql. Validated against the driver's supportedVersions() and used as a placement filter on matching healthy instances.")
    __properties: ClassVar[List[str]] = ["callerApp", "callerRun", "category", "createSchemaPrivilege", "pool", "precreateResource", "requestedCredentials", "schemaSuffix", "seed", "timeoutSeconds", "version"]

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

        if self.pool:
            _dict['pool'] = self.pool.to_dict()

        if self.requested_credentials:
            _dict['requestedCredentials'] = self.requested_credentials.to_dict()

        if self.seed:
            _dict['seed'] = self.seed.to_dict()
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
            "category": obj.get("category") if obj.get("category") is not None else 'postgresql',
            "createSchemaPrivilege": obj.get("createSchemaPrivilege"),
            "pool": PoolSpec.from_dict(obj["pool"]) if obj.get("pool") is not None else None,
            "precreateResource": obj.get("precreateResource"),
            "requestedCredentials": SlotCredentials.from_dict(obj["requestedCredentials"]) if obj.get("requestedCredentials") is not None else None,
            "schemaSuffix": obj.get("schemaSuffix"),
            "seed": PgSeedSpec.from_dict(obj["seed"]) if obj.get("seed") is not None else None,
            "timeoutSeconds": obj.get("timeoutSeconds"),
            "version": obj.get("version")
        })
        return _obj
