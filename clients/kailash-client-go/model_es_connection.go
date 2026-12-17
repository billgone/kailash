package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &EsConnection{}

type EsConnection struct {
	Category *string `json:"category,omitempty"`

	Host *string `json:"host,omitempty"`

	Port *int32 `json:"port,omitempty"`

	Scheme *string `json:"scheme,omitempty"`
}

func NewEsConnection() *EsConnection {
	this := EsConnection{}
	var category string = "elasticsearch"
	this.Category = &category
	return &this
}

func NewEsConnectionWithDefaults() *EsConnection {
	this := EsConnection{}
	var category string = "elasticsearch"
	this.Category = &category
	return &this
}

func (o *EsConnection) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *EsConnection) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *EsConnection) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *EsConnection) SetCategory(v string) {
	o.Category = &v
}

func (o *EsConnection) GetHost() string {
	if o == nil || IsNil(o.Host) {
		var ret string
		return ret
	}
	return *o.Host
}

func (o *EsConnection) GetHostOk() (*string, bool) {
	if o == nil || IsNil(o.Host) {
		return nil, false
	}
	return o.Host, true
}

func (o *EsConnection) HasHost() bool {
	if o != nil && !IsNil(o.Host) {
		return true
	}

	return false
}

func (o *EsConnection) SetHost(v string) {
	o.Host = &v
}

func (o *EsConnection) GetPort() int32 {
	if o == nil || IsNil(o.Port) {
		var ret int32
		return ret
	}
	return *o.Port
}

func (o *EsConnection) GetPortOk() (*int32, bool) {
	if o == nil || IsNil(o.Port) {
		return nil, false
	}
	return o.Port, true
}

func (o *EsConnection) HasPort() bool {
	if o != nil && !IsNil(o.Port) {
		return true
	}

	return false
}

func (o *EsConnection) SetPort(v int32) {
	o.Port = &v
}

func (o *EsConnection) GetScheme() string {
	if o == nil || IsNil(o.Scheme) {
		var ret string
		return ret
	}
	return *o.Scheme
}

func (o *EsConnection) GetSchemeOk() (*string, bool) {
	if o == nil || IsNil(o.Scheme) {
		return nil, false
	}
	return o.Scheme, true
}

func (o *EsConnection) HasScheme() bool {
	if o != nil && !IsNil(o.Scheme) {
		return true
	}

	return false
}

func (o *EsConnection) SetScheme(v string) {
	o.Scheme = &v
}

func (o EsConnection) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o EsConnection) ToMap() (map[string]interface{}, error) {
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

type NullableEsConnection struct {
	value *EsConnection
	isSet bool
}

func (v NullableEsConnection) Get() *EsConnection {
	return v.value
}

func (v *NullableEsConnection) Set(val *EsConnection) {
	v.value = val
	v.isSet = true
}

func (v NullableEsConnection) IsSet() bool {
	return v.isSet
}

func (v *NullableEsConnection) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableEsConnection(val *EsConnection) *NullableEsConnection {
	return &NullableEsConnection{value: val, isSet: true}
}

func (v NullableEsConnection) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableEsConnection) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
