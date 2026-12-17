package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &HatchetConnection{}

type HatchetConnection struct {
	Category *string `json:"category,omitempty"`

	Host *string `json:"host,omitempty"`

	ManagementUrl *string `json:"managementUrl,omitempty"`

	Port *int32 `json:"port,omitempty"`

	Scheme *string `json:"scheme,omitempty"`
}

func NewHatchetConnection() *HatchetConnection {
	this := HatchetConnection{}
	var category string = "hatchet"
	this.Category = &category
	return &this
}

func NewHatchetConnectionWithDefaults() *HatchetConnection {
	this := HatchetConnection{}
	var category string = "hatchet"
	this.Category = &category
	return &this
}

func (o *HatchetConnection) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *HatchetConnection) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *HatchetConnection) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *HatchetConnection) SetCategory(v string) {
	o.Category = &v
}

func (o *HatchetConnection) GetHost() string {
	if o == nil || IsNil(o.Host) {
		var ret string
		return ret
	}
	return *o.Host
}

func (o *HatchetConnection) GetHostOk() (*string, bool) {
	if o == nil || IsNil(o.Host) {
		return nil, false
	}
	return o.Host, true
}

func (o *HatchetConnection) HasHost() bool {
	if o != nil && !IsNil(o.Host) {
		return true
	}

	return false
}

func (o *HatchetConnection) SetHost(v string) {
	o.Host = &v
}

func (o *HatchetConnection) GetManagementUrl() string {
	if o == nil || IsNil(o.ManagementUrl) {
		var ret string
		return ret
	}
	return *o.ManagementUrl
}

func (o *HatchetConnection) GetManagementUrlOk() (*string, bool) {
	if o == nil || IsNil(o.ManagementUrl) {
		return nil, false
	}
	return o.ManagementUrl, true
}

func (o *HatchetConnection) HasManagementUrl() bool {
	if o != nil && !IsNil(o.ManagementUrl) {
		return true
	}

	return false
}

func (o *HatchetConnection) SetManagementUrl(v string) {
	o.ManagementUrl = &v
}

func (o *HatchetConnection) GetPort() int32 {
	if o == nil || IsNil(o.Port) {
		var ret int32
		return ret
	}
	return *o.Port
}

func (o *HatchetConnection) GetPortOk() (*int32, bool) {
	if o == nil || IsNil(o.Port) {
		return nil, false
	}
	return o.Port, true
}

func (o *HatchetConnection) HasPort() bool {
	if o != nil && !IsNil(o.Port) {
		return true
	}

	return false
}

func (o *HatchetConnection) SetPort(v int32) {
	o.Port = &v
}

func (o *HatchetConnection) GetScheme() string {
	if o == nil || IsNil(o.Scheme) {
		var ret string
		return ret
	}
	return *o.Scheme
}

func (o *HatchetConnection) GetSchemeOk() (*string, bool) {
	if o == nil || IsNil(o.Scheme) {
		return nil, false
	}
	return o.Scheme, true
}

func (o *HatchetConnection) HasScheme() bool {
	if o != nil && !IsNil(o.Scheme) {
		return true
	}

	return false
}

func (o *HatchetConnection) SetScheme(v string) {
	o.Scheme = &v
}

func (o HatchetConnection) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o HatchetConnection) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.Host) {
		toSerialize["host"] = o.Host
	}
	if !IsNil(o.ManagementUrl) {
		toSerialize["managementUrl"] = o.ManagementUrl
	}
	if !IsNil(o.Port) {
		toSerialize["port"] = o.Port
	}
	if !IsNil(o.Scheme) {
		toSerialize["scheme"] = o.Scheme
	}
	return toSerialize, nil
}

type NullableHatchetConnection struct {
	value *HatchetConnection
	isSet bool
}

func (v NullableHatchetConnection) Get() *HatchetConnection {
	return v.value
}

func (v *NullableHatchetConnection) Set(val *HatchetConnection) {
	v.value = val
	v.isSet = true
}

func (v NullableHatchetConnection) IsSet() bool {
	return v.isSet
}

func (v *NullableHatchetConnection) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableHatchetConnection(val *HatchetConnection) *NullableHatchetConnection {
	return &NullableHatchetConnection{value: val, isSet: true}
}

func (v NullableHatchetConnection) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableHatchetConnection) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
