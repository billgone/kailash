package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &ChromeConnection{}

type ChromeConnection struct {
	Category *string `json:"category,omitempty"`

	Host *string `json:"host,omitempty"`

	Path *string `json:"path,omitempty"`

	Port *int32 `json:"port,omitempty"`

	Scheme *string `json:"scheme,omitempty"`
}

func NewChromeConnection() *ChromeConnection {
	this := ChromeConnection{}
	var category string = "chrome"
	this.Category = &category
	return &this
}

func NewChromeConnectionWithDefaults() *ChromeConnection {
	this := ChromeConnection{}
	var category string = "chrome"
	this.Category = &category
	return &this
}

func (o *ChromeConnection) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *ChromeConnection) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *ChromeConnection) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *ChromeConnection) SetCategory(v string) {
	o.Category = &v
}

func (o *ChromeConnection) GetHost() string {
	if o == nil || IsNil(o.Host) {
		var ret string
		return ret
	}
	return *o.Host
}

func (o *ChromeConnection) GetHostOk() (*string, bool) {
	if o == nil || IsNil(o.Host) {
		return nil, false
	}
	return o.Host, true
}

func (o *ChromeConnection) HasHost() bool {
	if o != nil && !IsNil(o.Host) {
		return true
	}

	return false
}

func (o *ChromeConnection) SetHost(v string) {
	o.Host = &v
}

func (o *ChromeConnection) GetPath() string {
	if o == nil || IsNil(o.Path) {
		var ret string
		return ret
	}
	return *o.Path
}

func (o *ChromeConnection) GetPathOk() (*string, bool) {
	if o == nil || IsNil(o.Path) {
		return nil, false
	}
	return o.Path, true
}

func (o *ChromeConnection) HasPath() bool {
	if o != nil && !IsNil(o.Path) {
		return true
	}

	return false
}

func (o *ChromeConnection) SetPath(v string) {
	o.Path = &v
}

func (o *ChromeConnection) GetPort() int32 {
	if o == nil || IsNil(o.Port) {
		var ret int32
		return ret
	}
	return *o.Port
}

func (o *ChromeConnection) GetPortOk() (*int32, bool) {
	if o == nil || IsNil(o.Port) {
		return nil, false
	}
	return o.Port, true
}

func (o *ChromeConnection) HasPort() bool {
	if o != nil && !IsNil(o.Port) {
		return true
	}

	return false
}

func (o *ChromeConnection) SetPort(v int32) {
	o.Port = &v
}

func (o *ChromeConnection) GetScheme() string {
	if o == nil || IsNil(o.Scheme) {
		var ret string
		return ret
	}
	return *o.Scheme
}

func (o *ChromeConnection) GetSchemeOk() (*string, bool) {
	if o == nil || IsNil(o.Scheme) {
		return nil, false
	}
	return o.Scheme, true
}

func (o *ChromeConnection) HasScheme() bool {
	if o != nil && !IsNil(o.Scheme) {
		return true
	}

	return false
}

func (o *ChromeConnection) SetScheme(v string) {
	o.Scheme = &v
}

func (o ChromeConnection) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o ChromeConnection) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.Host) {
		toSerialize["host"] = o.Host
	}
	if !IsNil(o.Path) {
		toSerialize["path"] = o.Path
	}
	if !IsNil(o.Port) {
		toSerialize["port"] = o.Port
	}
	if !IsNil(o.Scheme) {
		toSerialize["scheme"] = o.Scheme
	}
	return toSerialize, nil
}

type NullableChromeConnection struct {
	value *ChromeConnection
	isSet bool
}

func (v NullableChromeConnection) Get() *ChromeConnection {
	return v.value
}

func (v *NullableChromeConnection) Set(val *ChromeConnection) {
	v.value = val
	v.isSet = true
}

func (v NullableChromeConnection) IsSet() bool {
	return v.isSet
}

func (v *NullableChromeConnection) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableChromeConnection(val *ChromeConnection) *NullableChromeConnection {
	return &NullableChromeConnection{value: val, isSet: true}
}

func (v NullableChromeConnection) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableChromeConnection) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
