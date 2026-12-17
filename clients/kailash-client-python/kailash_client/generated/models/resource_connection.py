  # noqa: E501

from __future__ import annotations
import json
import pprint
from pydantic import BaseModel, ConfigDict, Field, StrictStr, ValidationError, field_validator
from typing import Any, List, Optional
from kailash_client.generated.models.chrome_connection import ChromeConnection
from kailash_client.generated.models.demo_connection import DemoConnection
from kailash_client.generated.models.es_connection import EsConnection
from kailash_client.generated.models.hatchet_connection import HatchetConnection
from kailash_client.generated.models.minio_connection import MinioConnection
from kailash_client.generated.models.mysql_connection import MysqlConnection
from kailash_client.generated.models.pg_connection import PgConnection
from kailash_client.generated.models.rabbitmq_connection import RabbitmqConnection
from kailash_client.generated.models.redis_connection import RedisConnection
from kailash_client.generated.models.redis_ns_connection import RedisNsConnection
from kailash_client.generated.models.redis_pinned_connection import RedisPinnedConnection
from pydantic import StrictStr, Field
from typing import Union, List, Set, Optional, Dict
from typing_extensions import Literal, Self

RESOURCECONNECTION_ONE_OF_SCHEMAS = ["ChromeConnection", "DemoConnection", "EsConnection", "HatchetConnection", "MinioConnection", "MysqlConnection", "PgConnection", "RabbitmqConnection", "RedisConnection", "RedisNsConnection", "RedisPinnedConnection"]

class ResourceConnection(BaseModel):

    oneof_schema_1_validator: Optional[ChromeConnection] = None

    oneof_schema_2_validator: Optional[DemoConnection] = None

    oneof_schema_3_validator: Optional[EsConnection] = None

    oneof_schema_4_validator: Optional[HatchetConnection] = None

    oneof_schema_5_validator: Optional[MinioConnection] = None

    oneof_schema_6_validator: Optional[MysqlConnection] = None

    oneof_schema_7_validator: Optional[PgConnection] = None

    oneof_schema_8_validator: Optional[RabbitmqConnection] = None

    oneof_schema_9_validator: Optional[RedisConnection] = None

    oneof_schema_10_validator: Optional[RedisNsConnection] = None

    oneof_schema_11_validator: Optional[RedisPinnedConnection] = None
    actual_instance: Optional[Union[ChromeConnection, DemoConnection, EsConnection, HatchetConnection, MinioConnection, MysqlConnection, PgConnection, RabbitmqConnection, RedisConnection, RedisNsConnection, RedisPinnedConnection]] = None
    one_of_schemas: Set[str] = { "ChromeConnection", "DemoConnection", "EsConnection", "HatchetConnection", "MinioConnection", "MysqlConnection", "PgConnection", "RabbitmqConnection", "RedisConnection", "RedisNsConnection", "RedisPinnedConnection" }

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
        instance = ResourceConnection.model_construct()
        error_messages = []
        match = 0

        if not isinstance(v, ChromeConnection):
            error_messages.append(f"Error! Input type `{type(v)}` is not `ChromeConnection`")
        else:
            match += 1

        if not isinstance(v, DemoConnection):
            error_messages.append(f"Error! Input type `{type(v)}` is not `DemoConnection`")
        else:
            match += 1

        if not isinstance(v, EsConnection):
            error_messages.append(f"Error! Input type `{type(v)}` is not `EsConnection`")
        else:
            match += 1

        if not isinstance(v, HatchetConnection):
            error_messages.append(f"Error! Input type `{type(v)}` is not `HatchetConnection`")
        else:
            match += 1

        if not isinstance(v, MinioConnection):
            error_messages.append(f"Error! Input type `{type(v)}` is not `MinioConnection`")
        else:
            match += 1

        if not isinstance(v, MysqlConnection):
            error_messages.append(f"Error! Input type `{type(v)}` is not `MysqlConnection`")
        else:
            match += 1

        if not isinstance(v, PgConnection):
            error_messages.append(f"Error! Input type `{type(v)}` is not `PgConnection`")
        else:
            match += 1

        if not isinstance(v, RabbitmqConnection):
            error_messages.append(f"Error! Input type `{type(v)}` is not `RabbitmqConnection`")
        else:
            match += 1

        if not isinstance(v, RedisConnection):
            error_messages.append(f"Error! Input type `{type(v)}` is not `RedisConnection`")
        else:
            match += 1

        if not isinstance(v, RedisNsConnection):
            error_messages.append(f"Error! Input type `{type(v)}` is not `RedisNsConnection`")
        else:
            match += 1

        if not isinstance(v, RedisPinnedConnection):
            error_messages.append(f"Error! Input type `{type(v)}` is not `RedisPinnedConnection`")
        else:
            match += 1
        if match > 1:

            raise ValueError("Multiple matches found when setting `actual_instance` in ResourceConnection with oneOf schemas: ChromeConnection, DemoConnection, EsConnection, HatchetConnection, MinioConnection, MysqlConnection, PgConnection, RabbitmqConnection, RedisConnection, RedisNsConnection, RedisPinnedConnection. Details: " + ", ".join(error_messages))
        elif match == 0:

            raise ValueError("No match found when setting `actual_instance` in ResourceConnection with oneOf schemas: ChromeConnection, DemoConnection, EsConnection, HatchetConnection, MinioConnection, MysqlConnection, PgConnection, RabbitmqConnection, RedisConnection, RedisNsConnection, RedisPinnedConnection. Details: " + ", ".join(error_messages))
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

        if _data_type == "chrome":
            instance.actual_instance = ChromeConnection.from_json(json_str)
            return instance

        if _data_type == "demo":
            instance.actual_instance = DemoConnection.from_json(json_str)
            return instance

        if _data_type == "elasticsearch":
            instance.actual_instance = EsConnection.from_json(json_str)
            return instance

        if _data_type == "hatchet":
            instance.actual_instance = HatchetConnection.from_json(json_str)
            return instance

        if _data_type == "minio":
            instance.actual_instance = MinioConnection.from_json(json_str)
            return instance

        if _data_type == "mysql":
            instance.actual_instance = MysqlConnection.from_json(json_str)
            return instance

        if _data_type == "postgresql":
            instance.actual_instance = PgConnection.from_json(json_str)
            return instance

        if _data_type == "rabbitmq":
            instance.actual_instance = RabbitmqConnection.from_json(json_str)
            return instance

        if _data_type == "redis":
            instance.actual_instance = RedisConnection.from_json(json_str)
            return instance

        if _data_type == "redis-ns":
            instance.actual_instance = RedisNsConnection.from_json(json_str)
            return instance

        if _data_type == "redis-pinned":
            instance.actual_instance = RedisPinnedConnection.from_json(json_str)
            return instance

        try:
            instance.actual_instance = ChromeConnection.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = DemoConnection.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = EsConnection.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = HatchetConnection.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = MinioConnection.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = MysqlConnection.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = PgConnection.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = RabbitmqConnection.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = RedisConnection.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = RedisNsConnection.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        try:
            instance.actual_instance = RedisPinnedConnection.from_json(json_str)
            match += 1
        except (ValidationError, ValueError) as e:
            error_messages.append(str(e))

        if match > 1:

            raise ValueError("Multiple matches found when deserializing the JSON string into ResourceConnection with oneOf schemas: ChromeConnection, DemoConnection, EsConnection, HatchetConnection, MinioConnection, MysqlConnection, PgConnection, RabbitmqConnection, RedisConnection, RedisNsConnection, RedisPinnedConnection. Details: " + ", ".join(error_messages))
        elif match == 0:

            raise ValueError("No match found when deserializing the JSON string into ResourceConnection with oneOf schemas: ChromeConnection, DemoConnection, EsConnection, HatchetConnection, MinioConnection, MysqlConnection, PgConnection, RabbitmqConnection, RedisConnection, RedisNsConnection, RedisPinnedConnection. Details: " + ", ".join(error_messages))
        else:
            return instance

    def to_json(self) -> str:

        if self.actual_instance is None:
            return "null"

        if hasattr(self.actual_instance, "to_json") and callable(self.actual_instance.to_json):
            return self.actual_instance.to_json()
        else:
            return json.dumps(self.actual_instance)

    def to_dict(self) -> Optional[Union[Dict[str, Any], ChromeConnection, DemoConnection, EsConnection, HatchetConnection, MinioConnection, MysqlConnection, PgConnection, RabbitmqConnection, RedisConnection, RedisNsConnection, RedisPinnedConnection]]:

        if self.actual_instance is None:
            return None

        if hasattr(self.actual_instance, "to_dict") and callable(self.actual_instance.to_dict):
            return self.actual_instance.to_dict()
        else:

            return self.actual_instance

    def to_str(self) -> str:

        return pprint.pformat(self.model_dump())
