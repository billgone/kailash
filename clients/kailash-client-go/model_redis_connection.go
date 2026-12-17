package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &RedisConnection{}

type RedisConnection struct {
	Category *string `json:"category,omitempty"`

	ChannelPrefix *string `json:"channelPrefix,omitempty"`

	Db *int32 `json:"db,omitempty"`

	Host *string `json:"host,omitempty"`

	Port *int32 `json:"port,omitempty"`

	Scheme *string `json:"scheme,omitempty"`
}

func NewRedisConnection() *RedisConnection {
	this := RedisConnection{}
	var category string = "redis"
	this.Category = &category
	return &this
}

func NewRedisConnectionWithDefaults() *RedisConnection {
	this := RedisConnection{}
	var category string = "redis"
	this.Category = &category
	return &this
}

func (o *RedisConnection) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *RedisConnection) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *RedisConnection) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *RedisConnection) SetCategory(v string) {
	o.Category = &v
}

func (o *RedisConnection) GetChannelPrefix() string {
	if o == nil || IsNil(o.ChannelPrefix) {
		var ret string
		return ret
	}
	return *o.ChannelPrefix
}

func (o *RedisConnection) GetChannelPrefixOk() (*string, bool) {
	if o == nil || IsNil(o.ChannelPrefix) {
		return nil, false
	}
	return o.ChannelPrefix, true
}

func (o *RedisConnection) HasChannelPrefix() bool {
	if o != nil && !IsNil(o.ChannelPrefix) {
		return true
	}

	return false
}

func (o *RedisConnection) SetChannelPrefix(v string) {
	o.ChannelPrefix = &v
}

func (o *RedisConnection) GetDb() int32 {
	if o == nil || IsNil(o.Db) {
		var ret int32
		return ret
	}
	return *o.Db
}

func (o *RedisConnection) GetDbOk() (*int32, bool) {
	if o == nil || IsNil(o.Db) {
		return nil, false
	}
	return o.Db, true
}

func (o *RedisConnection) HasDb() bool {
	if o != nil && !IsNil(o.Db) {
		return true
	}

	return false
}

func (o *RedisConnection) SetDb(v int32) {
	o.Db = &v
}

func (o *RedisConnection) GetHost() string {
	if o == nil || IsNil(o.Host) {
		var ret string
		return ret
	}
	return *o.Host
}

func (o *RedisConnection) GetHostOk() (*string, bool) {
	if o == nil || IsNil(o.Host) {
		return nil, false
	}
	return o.Host, true
}

func (o *RedisConnection) HasHost() bool {
	if o != nil && !IsNil(o.Host) {
		return true
	}

	return false
}

func (o *RedisConnection) SetHost(v string) {
	o.Host = &v
}

func (o *RedisConnection) GetPort() int32 {
	if o == nil || IsNil(o.Port) {
		var ret int32
		return ret
	}
	return *o.Port
}

func (o *RedisConnection) GetPortOk() (*int32, bool) {
	if o == nil || IsNil(o.Port) {
		return nil, false
	}
	return o.Port, true
}

func (o *RedisConnection) HasPort() bool {
	if o != nil && !IsNil(o.Port) {
		return true
	}

	return false
}

func (o *RedisConnection) SetPort(v int32) {
	o.Port = &v
}

func (o *RedisConnection) GetScheme() string {
	if o == nil || IsNil(o.Scheme) {
		var ret string
		return ret
	}
	return *o.Scheme
}

func (o *RedisConnection) GetSchemeOk() (*string, bool) {
	if o == nil || IsNil(o.Scheme) {
		return nil, false
	}
	return o.Scheme, true
}

func (o *RedisConnection) HasScheme() bool {
	if o != nil && !IsNil(o.Scheme) {
		return true
	}

	return false
}

func (o *RedisConnection) SetScheme(v string) {
	o.Scheme = &v
}

func (o RedisConnection) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o RedisConnection) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.ChannelPrefix) {
		toSerialize["channelPrefix"] = o.ChannelPrefix
	}
	if !IsNil(o.Db) {
		toSerialize["db"] = o.Db
	}
	if !IsNil(o.Host) {
		toSerialize["host"] = o.Host
	}
	if !IsNil(o.Port) {
		toSerialize["port"] = o.Port
	}
	if !IsNil(o.Scheme) {
		toSerialize["scheme"] = o.Scheme
	}
	return toSerialize, nil
}

type NullableRedisConnection struct {
	value *RedisConnection
	isSet bool
}

func (v NullableRedisConnection) Get() *RedisConnection {
	return v.value
}

func (v *NullableRedisConnection) Set(val *RedisConnection) {
	v.value = val
	v.isSet = true
}

func (v NullableRedisConnection) IsSet() bool {
	return v.isSet
}

func (v *NullableRedisConnection) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableRedisConnection(val *RedisConnection) *NullableRedisConnection {
	return &NullableRedisConnection{value: val, isSet: true}
}

func (v NullableRedisConnection) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableRedisConnection) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
