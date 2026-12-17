package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &DemoConnection{}

type DemoConnection struct {
	Category *string `json:"category,omitempty"`

	Host *string `json:"host,omitempty"`

	Port *int32 `json:"port,omitempty"`

	Scheme *string `json:"scheme,omitempty"`
}

func NewDemoConnection() *DemoConnection {
	this := DemoConnection{}
	var category string = "demo"
	this.Category = &category
	return &this
}

func NewDemoConnectionWithDefaults() *DemoConnection {
	this := DemoConnection{}
	var category string = "demo"
	this.Category = &category
	return &this
}

func (o *DemoConnection) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *DemoConnection) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *DemoConnection) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *DemoConnection) SetCategory(v string) {
	o.Category = &v
}

func (o *DemoConnection) GetHost() string {
	if o == nil || IsNil(o.Host) {
		var ret string
		return ret
	}
	return *o.Host
}

func (o *DemoConnection) GetHostOk() (*string, bool) {
	if o == nil || IsNil(o.Host) {
		return nil, false
	}
	return o.Host, true
}

func (o *DemoConnection) HasHost() bool {
	if o != nil && !IsNil(o.Host) {
		return true
	}

	return false
}

func (o *DemoConnection) SetHost(v string) {
	o.Host = &v
}

func (o *DemoConnection) GetPort() int32 {
	if o == nil || IsNil(o.Port) {
		var ret int32
		return ret
	}
	return *o.Port
}

func (o *DemoConnection) GetPortOk() (*int32, bool) {
	if o == nil || IsNil(o.Port) {
		return nil, false
	}
	return o.Port, true
}

func (o *DemoConnection) HasPort() bool {
	if o != nil && !IsNil(o.Port) {
		return true
	}

	return false
}

func (o *DemoConnection) SetPort(v int32) {
	o.Port = &v
}

func (o *DemoConnection) GetScheme() string {
	if o == nil || IsNil(o.Scheme) {
		var ret string
		return ret
	}
	return *o.Scheme
}

func (o *DemoConnection) GetSchemeOk() (*string, bool) {
	if o == nil || IsNil(o.Scheme) {
		return nil, false
	}
	return o.Scheme, true
}

func (o *DemoConnection) HasScheme() bool {
	if o != nil && !IsNil(o.Scheme) {
		return true
	}

	return false
}

func (o *DemoConnection) SetScheme(v string) {
	o.Scheme = &v
}

func (o DemoConnection) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o DemoConnection) ToMap() (map[string]interface{}, error) {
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

type NullableDemoConnection struct {
	value *DemoConnection
	isSet bool
}

func (v NullableDemoConnection) Get() *DemoConnection {
	return v.value
}

func (v *NullableDemoConnection) Set(val *DemoConnection) {
	v.value = val
	v.isSet = true
}

func (v NullableDemoConnection) IsSet() bool {
	return v.isSet
}

func (v *NullableDemoConnection) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableDemoConnection(val *DemoConnection) *NullableDemoConnection {
	return &NullableDemoConnection{value: val, isSet: true}
}

func (v NullableDemoConnection) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableDemoConnection) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
