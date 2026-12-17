package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &MinioConnection{}

type MinioConnection struct {
	Category *string `json:"category,omitempty"`

	Host *string `json:"host,omitempty"`

	Port *int32 `json:"port,omitempty"`

	Scheme *string `json:"scheme,omitempty"`
}

func NewMinioConnection() *MinioConnection {
	this := MinioConnection{}
	var category string = "minio"
	this.Category = &category
	return &this
}

func NewMinioConnectionWithDefaults() *MinioConnection {
	this := MinioConnection{}
	var category string = "minio"
	this.Category = &category
	return &this
}

func (o *MinioConnection) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *MinioConnection) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *MinioConnection) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *MinioConnection) SetCategory(v string) {
	o.Category = &v
}

func (o *MinioConnection) GetHost() string {
	if o == nil || IsNil(o.Host) {
		var ret string
		return ret
	}
	return *o.Host
}

func (o *MinioConnection) GetHostOk() (*string, bool) {
	if o == nil || IsNil(o.Host) {
		return nil, false
	}
	return o.Host, true
}

func (o *MinioConnection) HasHost() bool {
	if o != nil && !IsNil(o.Host) {
		return true
	}

	return false
}

func (o *MinioConnection) SetHost(v string) {
	o.Host = &v
}

func (o *MinioConnection) GetPort() int32 {
	if o == nil || IsNil(o.Port) {
		var ret int32
		return ret
	}
	return *o.Port
}

func (o *MinioConnection) GetPortOk() (*int32, bool) {
	if o == nil || IsNil(o.Port) {
		return nil, false
	}
	return o.Port, true
}

func (o *MinioConnection) HasPort() bool {
	if o != nil && !IsNil(o.Port) {
		return true
	}

	return false
}

func (o *MinioConnection) SetPort(v int32) {
	o.Port = &v
}

func (o *MinioConnection) GetScheme() string {
	if o == nil || IsNil(o.Scheme) {
		var ret string
		return ret
	}
	return *o.Scheme
}

func (o *MinioConnection) GetSchemeOk() (*string, bool) {
	if o == nil || IsNil(o.Scheme) {
		return nil, false
	}
	return o.Scheme, true
}

func (o *MinioConnection) HasScheme() bool {
	if o != nil && !IsNil(o.Scheme) {
		return true
	}

	return false
}

func (o *MinioConnection) SetScheme(v string) {
	o.Scheme = &v
}

func (o MinioConnection) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o MinioConnection) ToMap() (map[string]interface{}, error) {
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

type NullableMinioConnection struct {
	value *MinioConnection
	isSet bool
}

func (v NullableMinioConnection) Get() *MinioConnection {
	return v.value
}

func (v *NullableMinioConnection) Set(val *MinioConnection) {
	v.value = val
	v.isSet = true
}

func (v NullableMinioConnection) IsSet() bool {
	return v.isSet
}

func (v *NullableMinioConnection) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableMinioConnection(val *MinioConnection) *NullableMinioConnection {
	return &NullableMinioConnection{value: val, isSet: true}
}

func (v NullableMinioConnection) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableMinioConnection) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
