package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &RedisNsConnection{}

type RedisNsConnection struct {
	Category *string `json:"category,omitempty"`

	Host *string `json:"host,omitempty"`

	Port *int32 `json:"port,omitempty"`

	Scheme *string `json:"scheme,omitempty"`
}

func NewRedisNsConnection() *RedisNsConnection {
	this := RedisNsConnection{}
	var category string = "redis-ns"
	this.Category = &category
	return &this
}

func NewRedisNsConnectionWithDefaults() *RedisNsConnection {
	this := RedisNsConnection{}
	var category string = "redis-ns"
	this.Category = &category
	return &this
}

func (o *RedisNsConnection) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *RedisNsConnection) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *RedisNsConnection) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *RedisNsConnection) SetCategory(v string) {
	o.Category = &v
}

func (o *RedisNsConnection) GetHost() string {
	if o == nil || IsNil(o.Host) {
		var ret string
		return ret
	}
	return *o.Host
}

func (o *RedisNsConnection) GetHostOk() (*string, bool) {
	if o == nil || IsNil(o.Host) {
		return nil, false
	}
	return o.Host, true
}

func (o *RedisNsConnection) HasHost() bool {
	if o != nil && !IsNil(o.Host) {
		return true
	}

	return false
}

func (o *RedisNsConnection) SetHost(v string) {
	o.Host = &v
}

func (o *RedisNsConnection) GetPort() int32 {
	if o == nil || IsNil(o.Port) {
		var ret int32
		return ret
	}
	return *o.Port
}

func (o *RedisNsConnection) GetPortOk() (*int32, bool) {
	if o == nil || IsNil(o.Port) {
		return nil, false
	}
	return o.Port, true
}

func (o *RedisNsConnection) HasPort() bool {
	if o != nil && !IsNil(o.Port) {
		return true
	}

	return false
}

func (o *RedisNsConnection) SetPort(v int32) {
	o.Port = &v
}

func (o *RedisNsConnection) GetScheme() string {
	if o == nil || IsNil(o.Scheme) {
		var ret string
		return ret
	}
	return *o.Scheme
}

func (o *RedisNsConnection) GetSchemeOk() (*string, bool) {
	if o == nil || IsNil(o.Scheme) {
		return nil, false
	}
	return o.Scheme, true
}

func (o *RedisNsConnection) HasScheme() bool {
	if o != nil && !IsNil(o.Scheme) {
		return true
	}

	return false
}

func (o *RedisNsConnection) SetScheme(v string) {
	o.Scheme = &v
}

func (o RedisNsConnection) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o RedisNsConnection) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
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

type NullableRedisNsConnection struct {
	value *RedisNsConnection
	isSet bool
}

func (v NullableRedisNsConnection) Get() *RedisNsConnection {
	return v.value
}

func (v *NullableRedisNsConnection) Set(val *RedisNsConnection) {
	v.value = val
	v.isSet = true
}

func (v NullableRedisNsConnection) IsSet() bool {
	return v.isSet
}

func (v *NullableRedisNsConnection) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableRedisNsConnection(val *RedisNsConnection) *NullableRedisNsConnection {
	return &NullableRedisNsConnection{value: val, isSet: true}
}

func (v NullableRedisNsConnection) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableRedisNsConnection) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
