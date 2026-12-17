  # noqa: E501

from __future__ import annotations
import json
import pprint
from pydantic import BaseModel, ConfigDict, Field, StrictStr, ValidationError, field_validator
from typing import Any, List, Optional
from kailash_client.generated.models.demo_seed_spec import DemoSeedSpec
from kailash_client.generated.models.es_seed_spec import EsSeedSpec
from kailash_client.generated.models.minio_seed_spec import MinioSeedSpec
from kailash_client.generated.models.mysql_seed_spec import MysqlSeedSpec
from kailash_client.generated.models.pg_seed_spec import PgSeedSpec
from kailash_client.generated.models.rabbitmq_seed_spec import RabbitmqSeedSpec
from kailash_client.generated.models.redis_ns_seed_spec import RedisNsSeedSpec
from kailash_client.generated.models.redis_pinned_seed_spec import RedisPinnedSeedSpec
from kailash_client.generated.models.redis_seed_spec import RedisSeedSpec
from pydantic import StrictStr, Field
from typing import Union, List, Set, Optional, Dict
from typing_extensions import Literal, Self

SEEDSPEC_ONE_OF_SCHEMAS = ["DemoSeedSpec", "EsSeedSpec", "MinioSeedSpec", "MysqlSeedSpec", "PgSeedSpec", "RabbitmqSeedSpec", "RedisNsSeedSpec", "RedisPinnedSeedSpec", "RedisSeedSpec"]

class SeedSpec(BaseModel):

    oneof_schema_1_validator: Optional[DemoSeedSpec] = None

    oneof_schema_2_validator: Optional[EsSeedSpec] = None

    oneof_schema_3_validator: Optional[MinioSeedSpec] = None

    oneof_schema_4_validator: Optional[MysqlSeedSpec] = None

    oneof_schema_5_validator: Optional[PgSeedSpec] = None

    oneof_schema_6_validator: Optional[RabbitmqSeedSpec] = None

    oneof_schema_7_validator: Optional[RedisSeedSpec] = None

    oneof_schema_8_validator: Optional[RedisNsSeedSpec] = None

    oneof_schema_9_validator: Optional[RedisPinnedSeedSpec] = None
    actual_instance: Optional[Union[DemoSeedSpec, EsSeedSpec, MinioSeedSpec, MysqlSeedSpec, PgSeedSpec, RabbitmqSeedSpec, RedisNsSeedSpec, RedisPinnedSeedSpec, RedisSeedSpec]] = None
    one_of_schemas: Set[str] = { "DemoSeedSpec", "EsSeedSpec", "MinioSeedSpec", "MysqlSeedSpec", "PgSeedSpec", "RabbitmqSeedSpec", "RedisNsSeedSpec", "RedisPinnedSeedSpec", "RedisSeedSpec" }

    model_config = ConfigDict(
        validate_assignment=True,
        protected_namespaces=(),
    )

    discriminator_value_class_map: Dict[str, str] = {
    }

    def __init__(self, *args, **kwargs) -> None:
        if args:
            if len(args) > 1:
                raise ValueError("If a position argument is used, only 1 is allowed to set `actual_instance`")
            if kwargs:
                raise ValueError("If a position argument is used, keyword arguments cannot be used.")
            super().__init__(actual_instance=args[0])
        else:
            super().__init__(**kwargs)

    @field_validator('actual_instance')
    def actual_instance_must_validate_oneof(cls, v):
        instance = SeedSpec.model_construct()
        error_messages = []
        match = 0

        if not isinstance(v, DemoSeedSpec):
            error_messages.append(f"Error! Input type `{type(v)}` is not `DemoSeedSpec`")
        else:
            match += 1

        if not isinstance(v, EsSeedSpec):
            error_messages.append(f"Error! Input type `{type(v)}` is not `EsSeedSpec`")
        else:
            match += 1

        if not isinstance(v, MinioSeedSpec):
            error_messages.append(f"Error! Input type `{type(v)}` is not `MinioSeedSpec`")
        else:
            match += 1

        if not isinstance(v, MysqlSeedSpec):
            error_messages.append(f"Error! Input type `{type(v)}` is not `MysqlSeedSpec`")
        else:
            match += 1

        if not isinstance(v, PgSeedSpec):
            error_messages.append(f"Error! Input type `{type(v)}` is not `PgSeedSpec`")
        else:
            match += 1

        if not isinstance(v, RabbitmqSeedSpec):
            error_messages.append(f"Error! Input type `{type(v)}` is not `RabbitmqSeedSpec`")
        else:
            match += 1

        if not isinstance(v, RedisSeedSpec):
            error_messages.append(f"Error! Input type `{type(v)}` is not `RedisSeedSpec`")
        else:
            match += 1

        if not isinstance(v, RedisNsSeedSpec):
            error_messages.append(f"Error! Input type `{type(v)}` is not `RedisNsSeedSpec`")
        else:
            match += 1

        if not isinstance(v, RedisPinnedSeedSpec):
            error_messages.append(f"Error! Input type `{type(v)}` is not `RedisPinnedSeedSpec`")
        else:
            match += 1
        if match > 1:

            raise ValueError("Multiple matches found when setting `actual_instance` in SeedSpec with oneOf schemas: DemoSeedSpec, EsSeedSpec, MinioSeedSpec, MysqlSeedSpec, PgSeedSpec, RabbitmqSeedSpec, RedisNsSeedSpec, RedisPinnedSeedSpec, RedisSeedSpec. Details: " + ", ".join(error_messages))
        elif match == 0:

            raise ValueError("No match found when setting `actual_instance` in SeedSpec with oneOf schemas: DemoSeedSpec, EsSeedSpec, MinioSeedSpec, MysqlSeedSpec, PgSeedSpec, RabbitmqSeedSpec, RedisNsSeedSpec, RedisPinnedSeedSpec, RedisSeedSpec. Details: " + ", ".join(error_messages))
        else:
            return v

    @classmethod
    def from_dict(cls, obj: Union[str, Dict[str, Any]]) -> Self:
        return cls.from_json(json.dumps(obj))

    @classmethod
    def from_json(cls, json_str: str) -> Self:

        instance = cls.model_construct()
        error_messages = []
        match = 0

        _data_type = json.loads(json_str).get("category")
        if not _data_type:
            raise ValueError("Failed to lookup data type from the field `category` in the input.")

        if _data_type == "demo":
            instance.actual_instance = DemoSeedSpec.from_json(json_str)
            return instance

        if _data_type == "elasticsearch":
            instance.actual_instance = EsSeedSpec.from_json(json_str)
            return instance

        if _data_type == "minio":
            instance.actual_instance = MinioSeedSpec.from_json(json_str)
            return instance

        if _data_type == "mysql":
            instance.actual_instance = MysqlSeedSpec.from_json(json_str)
            return instance

        if _data_type == "postgresql":
            instance.actual_instance = PgSeedSpec.from_json(json_str)
            return instance

        if _data_type == "rabbitmq":
            instance.actual_instance = RabbitmqSeedSpec.from_json(json_str)
            return instance

        if _data_type == "redis":
            instance.actual_instance = RedisSeedSpec.from_json(json_str)
            return instance

        if _data_type == "redis-ns":
            instance.actual_instance = RedisNsSeedSpec.from_json(json_str)
            return instance

        if _data_type == "redis-pinned":
            instance.actual_instance = RedisPinnedSeedSpec.from_json(json_str)
            return instance

        try:
            instance.actual_instance = DemoSeedSpec.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = EsSeedSpec.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = MinioSeedSpec.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = MysqlSeedSpec.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = PgSeedSpec.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = RabbitmqSeedSpec.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = RedisSeedSpec.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = RedisNsSeedSpec.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = RedisPinnedSeedSpec.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        if match > 1:

            raise ValueError("Multiple matches found when deserializing the JSON string into SeedSpec with oneOf schemas: DemoSeedSpec, EsSeedSpec, MinioSeedSpec, MysqlSeedSpec, PgSeedSpec, RabbitmqSeedSpec, RedisNsSeedSpec, RedisPinnedSeedSpec, RedisSeedSpec. Details: " + ", ".join(error_messages))
        elif match == 0:

            raise ValueError("No match found when deserializing the JSON string into SeedSpec with oneOf schemas: DemoSeedSpec, EsSeedSpec, MinioSeedSpec, MysqlSeedSpec, PgSeedSpec, RabbitmqSeedSpec, RedisNsSeedSpec, RedisPinnedSeedSpec, RedisSeedSpec. Details: " + ", ".join(error_messages))
        else:
            return instance

    def to_json(self) -> str:

        if self.actual_instance is None:
            return "null"

        if hasattr(self.actual_instance, "to_json") and callable(self.actual_instance.to_json):
            return self.actual_instance.to_json()
        else:
            return json.dumps(self.actual_instance)

    def to_dict(self) -> Optional[Union[Dict[str, Any], DemoSeedSpec, EsSeedSpec, MinioSeedSpec, MysqlSeedSpec, PgSeedSpec, RabbitmqSeedSpec, RedisNsSeedSpec, RedisPinnedSeedSpec, RedisSeedSpec]]:

        if self.actual_instance is None:
            return None

        if hasattr(self.actual_instance, "to_dict") and callable(self.actual_instance.to_dict):
            return self.actual_instance.to_dict()
        else:

            return self.actual_instance

    def to_str(self) -> str:

        return pprint.pformat(self.model_dump())
