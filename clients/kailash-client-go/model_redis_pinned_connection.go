package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &RedisPinnedConnection{}

type RedisPinnedConnection struct {
	Category *string `json:"category,omitempty"`

	Db *int32 `json:"db,omitempty"`

	Host *string `json:"host,omitempty"`

	Port *int32 `json:"port,omitempty"`

	Scheme *string `json:"scheme,omitempty"`
}

func NewRedisPinnedConnection() *RedisPinnedConnection {
	this := RedisPinnedConnection{}
	var category string = "redis-pinned"
	this.Category = &category
	return &this
}

func NewRedisPinnedConnectionWithDefaults() *RedisPinnedConnection {
	this := RedisPinnedConnection{}
	var category string = "redis-pinned"
	this.Category = &category
	return &this
}

func (o *RedisPinnedConnection) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *RedisPinnedConnection) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *RedisPinnedConnection) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *RedisPinnedConnection) SetCategory(v string) {
	o.Category = &v
}

func (o *RedisPinnedConnection) GetDb() int32 {
	if o == nil || IsNil(o.Db) {
		var ret int32
		return ret
	}
	return *o.Db
}

func (o *RedisPinnedConnection) GetDbOk() (*int32, bool) {
	if o == nil || IsNil(o.Db) {
		return nil, false
	}
	return o.Db, true
}

func (o *RedisPinnedConnection) HasDb() bool {
	if o != nil && !IsNil(o.Db) {
		return true
	}

	return false
}

func (o *RedisPinnedConnection) SetDb(v int32) {
	o.Db = &v
}

func (o *RedisPinnedConnection) GetHost() string {
	if o == nil || IsNil(o.Host) {
		var ret string
		return ret
	}
	return *o.Host
}

func (o *RedisPinnedConnection) GetHostOk() (*string, bool) {
	if o == nil || IsNil(o.Host) {
		return nil, false
	}
	return o.Host, true
}

func (o *RedisPinnedConnection) HasHost() bool {
	if o != nil && !IsNil(o.Host) {
		return true
	}

	return false
}

func (o *RedisPinnedConnection) SetHost(v string) {
	o.Host = &v
}

func (o *RedisPinnedConnection) GetPort() int32 {
	if o == nil || IsNil(o.Port) {
		var ret int32
		return ret
	}
	return *o.Port
}

func (o *RedisPinnedConnection) GetPortOk() (*int32, bool) {
	if o == nil || IsNil(o.Port) {
		return nil, false
	}
	return o.Port, true
}

func (o *RedisPinnedConnection) HasPort() bool {
	if o != nil && !IsNil(o.Port) {
		return true
	}

	return false
}

func (o *RedisPinnedConnection) SetPort(v int32) {
	o.Port = &v
}

func (o *RedisPinnedConnection) GetScheme() string {
	if o == nil || IsNil(o.Scheme) {
		var ret string
		return ret
	}
	return *o.Scheme
}

func (o *RedisPinnedConnection) GetSchemeOk() (*string, bool) {
	if o == nil || IsNil(o.Scheme) {
		return nil, false
	}
	return o.Scheme, true
}

func (o *RedisPinnedConnection) HasScheme() bool {
	if o != nil && !IsNil(o.Scheme) {
		return true
	}

	return false
}

func (o *RedisPinnedConnection) SetScheme(v string) {
	o.Scheme = &v
}

func (o RedisPinnedConnection) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o RedisPinnedConnection) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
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

type NullableRedisPinnedConnection struct {
	value *RedisPinnedConnection
	isSet bool
}

func (v NullableRedisPinnedConnection) Get() *RedisPinnedConnection {
	return v.value
}

func (v *NullableRedisPinnedConnection) Set(val *RedisPinnedConnection) {
	v.value = val
	v.isSet = true
}

func (v NullableRedisPinnedConnection) IsSet() bool {
	return v.isSet
}

func (v *NullableRedisPinnedConnection) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableRedisPinnedConnection(val *RedisPinnedConnection) *NullableRedisPinnedConnection {
	return &NullableRedisPinnedConnection{value: val, isSet: true}
}

func (v NullableRedisPinnedConnection) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableRedisPinnedConnection) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
