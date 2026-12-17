package kailashclient

import (
	"encoding/json"
	"fmt"
)

type ResourceConnection struct {
	ChromeConnection      *ChromeConnection
	DemoConnection        *DemoConnection
	EsConnection          *EsConnection
	HatchetConnection     *HatchetConnection
	MinioConnection       *MinioConnection
	MysqlConnection       *MysqlConnection
	PgConnection          *PgConnection
	RabbitmqConnection    *RabbitmqConnection
	RedisConnection       *RedisConnection
	RedisNsConnection     *RedisNsConnection
	RedisPinnedConnection *RedisPinnedConnection
}

func ChromeConnectionAsResourceConnection(v *ChromeConnection) ResourceConnection {
	return ResourceConnection{
		ChromeConnection: v,
	}
}

func DemoConnectionAsResourceConnection(v *DemoConnection) ResourceConnection {
	return ResourceConnection{
		DemoConnection: v,
	}
}

func EsConnectionAsResourceConnection(v *EsConnection) ResourceConnection {
	return ResourceConnection{
		EsConnection: v,
	}
}

func HatchetConnectionAsResourceConnection(v *HatchetConnection) ResourceConnection {
	return ResourceConnection{
		HatchetConnection: v,
	}
}

func MinioConnectionAsResourceConnection(v *MinioConnection) ResourceConnection {
	return ResourceConnection{
		MinioConnection: v,
	}
}

func MysqlConnectionAsResourceConnection(v *MysqlConnection) ResourceConnection {
	return ResourceConnection{
		MysqlConnection: v,
	}
}

func PgConnectionAsResourceConnection(v *PgConnection) ResourceConnection {
	return ResourceConnection{
		PgConnection: v,
	}
}

func RabbitmqConnectionAsResourceConnection(v *RabbitmqConnection) ResourceConnection {
	return ResourceConnection{
		RabbitmqConnection: v,
	}
}

func RedisConnectionAsResourceConnection(v *RedisConnection) ResourceConnection {
	return ResourceConnection{
		RedisConnection: v,
	}
}

func RedisNsConnectionAsResourceConnection(v *RedisNsConnection) ResourceConnection {
	return ResourceConnection{
		RedisNsConnection: v,
	}
}

func RedisPinnedConnectionAsResourceConnection(v *RedisPinnedConnection) ResourceConnection {
	return ResourceConnection{
		RedisPinnedConnection: v,
	}
}

func (dst *ResourceConnection) UnmarshalJSON(data []byte) error {
	var err error

	var jsonDict map[string]interface{}
	err = newStrictDecoder(data).Decode(&jsonDict)
	if err != nil {
		return fmt.Errorf("failed to unmarshal JSON into map for the discriminator lookup")
	}

	if jsonDict["category"] == "chrome" {
		err = newStrictDecoder(data).Decode(&dst.ChromeConnection)
		if err == nil {
			return nil
		} else {
			dst.ChromeConnection = nil
			return fmt.Errorf("failed to unmarshal ResourceConnection as ChromeConnection: %s", err.Error())
		}
	}

	if jsonDict["category"] == "demo" {
		err = newStrictDecoder(data).Decode(&dst.DemoConnection)
		if err == nil {
			return nil
		} else {
			dst.DemoConnection = nil
			return fmt.Errorf("failed to unmarshal ResourceConnection as DemoConnection: %s", err.Error())
		}
	}

	if jsonDict["category"] == "elasticsearch" {
		err = newStrictDecoder(data).Decode(&dst.EsConnection)
		if err == nil {
			return nil
		} else {
			dst.EsConnection = nil
			return fmt.Errorf("failed to unmarshal ResourceConnection as EsConnection: %s", err.Error())
		}
	}

	if jsonDict["category"] == "hatchet" {
		err = newStrictDecoder(data).Decode(&dst.HatchetConnection)
		if err == nil {
			return nil
		} else {
			dst.HatchetConnection = nil
			return fmt.Errorf("failed to unmarshal ResourceConnection as HatchetConnection: %s", err.Error())
		}
	}

	if jsonDict["category"] == "minio" {
		err = newStrictDecoder(data).Decode(&dst.MinioConnection)
		if err == nil {
			return nil
		} else {
			dst.MinioConnection = nil
			return fmt.Errorf("failed to unmarshal ResourceConnection as MinioConnection: %s", err.Error())
		}
	}

	if jsonDict["category"] == "mysql" {
		err = newStrictDecoder(data).Decode(&dst.MysqlConnection)
		if err == nil {
			return nil
		} else {
			dst.MysqlConnection = nil
			return fmt.Errorf("failed to unmarshal ResourceConnection as MysqlConnection: %s", err.Error())
		}
	}

	if jsonDict["category"] == "postgresql" {
		err = newStrictDecoder(data).Decode(&dst.PgConnection)
		if err == nil {
			return nil
		} else {
			dst.PgConnection = nil
			return fmt.Errorf("failed to unmarshal ResourceConnection as PgConnection: %s", err.Error())
		}
	}

	if jsonDict["category"] == "rabbitmq" {
		err = newStrictDecoder(data).Decode(&dst.RabbitmqConnection)
		if err == nil {
			return nil
		} else {
			dst.RabbitmqConnection = nil
			return fmt.Errorf("failed to unmarshal ResourceConnection as RabbitmqConnection: %s", err.Error())
		}
	}

	if jsonDict["category"] == "redis" {
		err = newStrictDecoder(data).Decode(&dst.RedisConnection)
		if err == nil {
			return nil
		} else {
			dst.RedisConnection = nil
			return fmt.Errorf("failed to unmarshal ResourceConnection as RedisConnection: %s", err.Error())
		}
	}

	if jsonDict["category"] == "redis-ns" {
		err = newStrictDecoder(data).Decode(&dst.RedisNsConnection)
		if err == nil {
			return nil
		} else {
			dst.RedisNsConnection = nil
			return fmt.Errorf("failed to unmarshal ResourceConnection as RedisNsConnection: %s", err.Error())
		}
	}

	if jsonDict["category"] == "redis-pinned" {
		err = newStrictDecoder(data).Decode(&dst.RedisPinnedConnection)
		if err == nil {
			return nil
		} else {
			dst.RedisPinnedConnection = nil
			return fmt.Errorf("failed to unmarshal ResourceConnection as RedisPinnedConnection: %s", err.Error())
		}
	}

	return fmt.Errorf("failed to unmarshal ResourceConnection: oneOf discriminator 'category' value %v not in mapping", jsonDict["category"])
}

func (src ResourceConnection) MarshalJSON() ([]byte, error) {
	if src.ChromeConnection != nil {
		return json.Marshal(&src.ChromeConnection)
	}

	if src.DemoConnection != nil {
		return json.Marshal(&src.DemoConnection)
	}

	if src.EsConnection != nil {
		return json.Marshal(&src.EsConnection)
	}

	if src.HatchetConnection != nil {
		return json.Marshal(&src.HatchetConnection)
	}

	if src.MinioConnection != nil {
		return json.Marshal(&src.MinioConnection)
	}

	if src.MysqlConnection != nil {
		return json.Marshal(&src.MysqlConnection)
	}

	if src.PgConnection != nil {
		return json.Marshal(&src.PgConnection)
	}

	if src.RabbitmqConnection != nil {
		return json.Marshal(&src.RabbitmqConnection)
	}

	if src.RedisConnection != nil {
		return json.Marshal(&src.RedisConnection)
	}

	if src.RedisNsConnection != nil {
		return json.Marshal(&src.RedisNsConnection)
	}

	if src.RedisPinnedConnection != nil {
		return json.Marshal(&src.RedisPinnedConnection)
	}

	return nil, nil
}

func (obj *ResourceConnection) GetActualInstance() interface{} {
	if obj == nil {
		return nil
	}
	if obj.ChromeConnection != nil {
		return obj.ChromeConnection
	}

	if obj.DemoConnection != nil {
		return obj.DemoConnection
	}

	if obj.EsConnection != nil {
		return obj.EsConnection
	}

	if obj.HatchetConnection != nil {
		return obj.HatchetConnection
	}

	if obj.MinioConnection != nil {
		return obj.MinioConnection
	}

	if obj.MysqlConnection != nil {
		return obj.MysqlConnection
	}

	if obj.PgConnection != nil {
		return obj.PgConnection
	}

	if obj.RabbitmqConnection != nil {
		return obj.RabbitmqConnection
	}

	if obj.RedisConnection != nil {
		return obj.RedisConnection
	}

	if obj.RedisNsConnection != nil {
		return obj.RedisNsConnection
	}

	if obj.RedisPinnedConnection != nil {
		return obj.RedisPinnedConnection
	}

	return nil
}

func (obj ResourceConnection) GetActualInstanceValue() interface{} {
	if obj.ChromeConnection != nil {
		return *obj.ChromeConnection
	}

	if obj.DemoConnection != nil {
		return *obj.DemoConnection
	}

	if obj.EsConnection != nil {
		return *obj.EsConnection
	}

	if obj.HatchetConnection != nil {
		return *obj.HatchetConnection
	}

	if obj.MinioConnection != nil {
		return *obj.MinioConnection
	}

	if obj.MysqlConnection != nil {
		return *obj.MysqlConnection
	}

	if obj.PgConnection != nil {
		return *obj.PgConnection
	}

	if obj.RabbitmqConnection != nil {
		return *obj.RabbitmqConnection
	}

	if obj.RedisConnection != nil {
		return *obj.RedisConnection
	}

	if obj.RedisNsConnection != nil {
		return *obj.RedisNsConnection
	}

	if obj.RedisPinnedConnection != nil {
		return *obj.RedisPinnedConnection
	}

	return nil
}

type NullableResourceConnection struct {
	value *ResourceConnection
	isSet bool
}

func (v NullableResourceConnection) Get() *ResourceConnection {
	return v.value
}

func (v *NullableResourceConnection) Set(val *ResourceConnection) {
	v.value = val
	v.isSet = true
}

func (v NullableResourceConnection) IsSet() bool {
	return v.isSet
}

func (v *NullableResourceConnection) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableResourceConnection(val *ResourceConnection) *NullableResourceConnection {
	return &NullableResourceConnection{value: val, isSet: true}
}

func (v NullableResourceConnection) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableResourceConnection) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
