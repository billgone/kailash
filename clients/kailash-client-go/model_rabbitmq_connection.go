package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &RabbitmqConnection{}

type RabbitmqConnection struct {
	Category *string `json:"category,omitempty"`

	Host *string `json:"host,omitempty"`

	ManagementUrl *string `json:"managementUrl,omitempty"`

	Port *int32 `json:"port,omitempty"`

	Scheme *string `json:"scheme,omitempty"`

	Vhost *string `json:"vhost,omitempty"`
}

func NewRabbitmqConnection() *RabbitmqConnection {
	this := RabbitmqConnection{}
	var category string = "rabbitmq"
	this.Category = &category
	return &this
}

func NewRabbitmqConnectionWithDefaults() *RabbitmqConnection {
	this := RabbitmqConnection{}
	var category string = "rabbitmq"
	this.Category = &category
	return &this
}

func (o *RabbitmqConnection) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *RabbitmqConnection) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *RabbitmqConnection) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *RabbitmqConnection) SetCategory(v string) {
	o.Category = &v
}

func (o *RabbitmqConnection) GetHost() string {
	if o == nil || IsNil(o.Host) {
		var ret string
		return ret
	}
	return *o.Host
}

func (o *RabbitmqConnection) GetHostOk() (*string, bool) {
	if o == nil || IsNil(o.Host) {
		return nil, false
	}
	return o.Host, true
}

func (o *RabbitmqConnection) HasHost() bool {
	if o != nil && !IsNil(o.Host) {
		return true
	}

	return false
}

func (o *RabbitmqConnection) SetHost(v string) {
	o.Host = &v
}

func (o *RabbitmqConnection) GetManagementUrl() string {
	if o == nil || IsNil(o.ManagementUrl) {
		var ret string
		return ret
	}
	return *o.ManagementUrl
}

func (o *RabbitmqConnection) GetManagementUrlOk() (*string, bool) {
	if o == nil || IsNil(o.ManagementUrl) {
		return nil, false
	}
	return o.ManagementUrl, true
}

func (o *RabbitmqConnection) HasManagementUrl() bool {
	if o != nil && !IsNil(o.ManagementUrl) {
		return true
	}

	return false
}

func (o *RabbitmqConnection) SetManagementUrl(v string) {
	o.ManagementUrl = &v
}

func (o *RabbitmqConnection) GetPort() int32 {
	if o == nil || IsNil(o.Port) {
		var ret int32
		return ret
	}
	return *o.Port
}

func (o *RabbitmqConnection) GetPortOk() (*int32, bool) {
	if o == nil || IsNil(o.Port) {
		return nil, false
	}
	return o.Port, true
}

func (o *RabbitmqConnection) HasPort() bool {
	if o != nil && !IsNil(o.Port) {
		return true
	}

	return false
}

func (o *RabbitmqConnection) SetPort(v int32) {
	o.Port = &v
}

func (o *RabbitmqConnection) GetScheme() string {
	if o == nil || IsNil(o.Scheme) {
		var ret string
		return ret
	}
	return *o.Scheme
}

func (o *RabbitmqConnection) GetSchemeOk() (*string, bool) {
	if o == nil || IsNil(o.Scheme) {
		return nil, false
	}
	return o.Scheme, true
}

func (o *RabbitmqConnection) HasScheme() bool {
	if o != nil && !IsNil(o.Scheme) {
		return true
	}

	return false
}

func (o *RabbitmqConnection) SetScheme(v string) {
	o.Scheme = &v
}

func (o *RabbitmqConnection) GetVhost() string {
	if o == nil || IsNil(o.Vhost) {
		var ret string
		return ret
	}
	return *o.Vhost
}

func (o *RabbitmqConnection) GetVhostOk() (*string, bool) {
	if o == nil || IsNil(o.Vhost) {
		return nil, false
	}
	return o.Vhost, true
}

func (o *RabbitmqConnection) HasVhost() bool {
	if o != nil && !IsNil(o.Vhost) {
		return true
	}

	return false
}

func (o *RabbitmqConnection) SetVhost(v string) {
	o.Vhost = &v
}

func (o RabbitmqConnection) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o RabbitmqConnection) ToMap() (map[string]interface{}, error) {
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
	if !IsNil(o.Vhost) {
		toSerialize["vhost"] = o.Vhost
	}
	return toSerialize, nil
}

type NullableRabbitmqConnection struct {
	value *RabbitmqConnection
	isSet bool
}

func (v NullableRabbitmqConnection) Get() *RabbitmqConnection {
	return v.value
}

func (v *NullableRabbitmqConnection) Set(val *RabbitmqConnection) {
	v.value = val
	v.isSet = true
}

func (v NullableRabbitmqConnection) IsSet() bool {
	return v.isSet
}

func (v *NullableRabbitmqConnection) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableRabbitmqConnection(val *RabbitmqConnection) *NullableRabbitmqConnection {
	return &NullableRabbitmqConnection{value: val, isSet: true}
}

func (v NullableRabbitmqConnection) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableRabbitmqConnection) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
