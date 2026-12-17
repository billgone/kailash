package kailashclient

import (
	"bytes"
	"encoding/json"
	"fmt"
)

var _ MappedNullable = &BindingDecl{}

type BindingDecl struct {
	Arguments   map[string]map[string]interface{} `json:"arguments,omitempty"`
	Destination string                            `json:"destination"`
	RoutingKey  *string                           `json:"routingKey,omitempty"`
	Source      string                            `json:"source"`
}

type _BindingDecl BindingDecl

func NewBindingDecl(destination string, source string) *BindingDecl {
	this := BindingDecl{}
	this.Destination = destination
	this.Source = source
	return &this
}

func NewBindingDeclWithDefaults() *BindingDecl {
	this := BindingDecl{}
	return &this
}

func (o *BindingDecl) GetArguments() map[string]map[string]interface{} {
	if o == nil || IsNil(o.Arguments) {
		var ret map[string]map[string]interface{}
		return ret
	}
	return o.Arguments
}

func (o *BindingDecl) GetArgumentsOk() (map[string]map[string]interface{}, bool) {
	if o == nil || IsNil(o.Arguments) {
		return map[string]map[string]interface{}{}, false
	}
	return o.Arguments, true
}

func (o *BindingDecl) HasArguments() bool {
	if o != nil && !IsNil(o.Arguments) {
		return true
	}

	return false
}

func (o *BindingDecl) SetArguments(v map[string]map[string]interface{}) {
	o.Arguments = v
}

func (o *BindingDecl) GetDestination() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.Destination
}

func (o *BindingDecl) GetDestinationOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.Destination, true
}

func (o *BindingDecl) SetDestination(v string) {
	o.Destination = v
}

func (o *BindingDecl) GetRoutingKey() string {
	if o == nil || IsNil(o.RoutingKey) {
		var ret string
		return ret
	}
	return *o.RoutingKey
}

func (o *BindingDecl) GetRoutingKeyOk() (*string, bool) {
	if o == nil || IsNil(o.RoutingKey) {
		return nil, false
	}
	return o.RoutingKey, true
}

func (o *BindingDecl) HasRoutingKey() bool {
	if o != nil && !IsNil(o.RoutingKey) {
		return true
	}

	return false
}

func (o *BindingDecl) SetRoutingKey(v string) {
	o.RoutingKey = &v
}

func (o *BindingDecl) GetSource() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.Source
}

func (o *BindingDecl) GetSourceOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.Source, true
}

func (o *BindingDecl) SetSource(v string) {
	o.Source = v
}

func (o BindingDecl) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o BindingDecl) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Arguments) {
		toSerialize["arguments"] = o.Arguments
	}
	toSerialize["destination"] = o.Destination
	if !IsNil(o.RoutingKey) {
		toSerialize["routingKey"] = o.RoutingKey
	}
	toSerialize["source"] = o.Source
	return toSerialize, nil
}

func (o *BindingDecl) UnmarshalJSON(data []byte) (err error) {
	requiredProperties := []string{
		"destination",
		"source",
	}

	allProperties := make(map[string]interface{})

	err = json.Unmarshal(data, &allProperties)

	if err != nil {
		return err
	}

	for _, requiredProperty := range requiredProperties {
		if _, exists := allProperties[requiredProperty]; !exists {
			return fmt.Errorf("no value given for required property %v", requiredProperty)
		}
	}

	varBindingDecl := _BindingDecl{}

	decoder := json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	err = decoder.Decode(&varBindingDecl)

	if err != nil {
		return err
	}

	*o = BindingDecl(varBindingDecl)

	return err
}

type NullableBindingDecl struct {
	value *BindingDecl
	isSet bool
}

func (v NullableBindingDecl) Get() *BindingDecl {
	return v.value
}

func (v *NullableBindingDecl) Set(val *BindingDecl) {
	v.value = val
	v.isSet = true
}

func (v NullableBindingDecl) IsSet() bool {
	return v.isSet
}

func (v *NullableBindingDecl) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableBindingDecl(val *BindingDecl) *NullableBindingDecl {
	return &NullableBindingDecl{value: val, isSet: true}
}

func (v NullableBindingDecl) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableBindingDecl) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
