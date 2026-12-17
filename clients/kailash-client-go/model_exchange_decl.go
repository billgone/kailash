package kailashclient

import (
	"bytes"
	"encoding/json"
	"fmt"
)

var _ MappedNullable = &ExchangeDecl{}

type ExchangeDecl struct {
	Arguments map[string]map[string]interface{} `json:"arguments,omitempty"`
	Durable   *bool                             `json:"durable,omitempty"`
	Name      string                            `json:"name"`
	Type      string                            `json:"type"`
}

type _ExchangeDecl ExchangeDecl

func NewExchangeDecl(name string, type_ string) *ExchangeDecl {
	this := ExchangeDecl{}
	this.Name = name
	this.Type = type_
	return &this
}

func NewExchangeDeclWithDefaults() *ExchangeDecl {
	this := ExchangeDecl{}
	return &this
}

func (o *ExchangeDecl) GetArguments() map[string]map[string]interface{} {
	if o == nil || IsNil(o.Arguments) {
		var ret map[string]map[string]interface{}
		return ret
	}
	return o.Arguments
}

func (o *ExchangeDecl) GetArgumentsOk() (map[string]map[string]interface{}, bool) {
	if o == nil || IsNil(o.Arguments) {
		return map[string]map[string]interface{}{}, false
	}
	return o.Arguments, true
}

func (o *ExchangeDecl) HasArguments() bool {
	if o != nil && !IsNil(o.Arguments) {
		return true
	}

	return false
}

func (o *ExchangeDecl) SetArguments(v map[string]map[string]interface{}) {
	o.Arguments = v
}

func (o *ExchangeDecl) GetDurable() bool {
	if o == nil || IsNil(o.Durable) {
		var ret bool
		return ret
	}
	return *o.Durable
}

func (o *ExchangeDecl) GetDurableOk() (*bool, bool) {
	if o == nil || IsNil(o.Durable) {
		return nil, false
	}
	return o.Durable, true
}

func (o *ExchangeDecl) HasDurable() bool {
	if o != nil && !IsNil(o.Durable) {
		return true
	}

	return false
}

func (o *ExchangeDecl) SetDurable(v bool) {
	o.Durable = &v
}

func (o *ExchangeDecl) GetName() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.Name
}

func (o *ExchangeDecl) GetNameOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.Name, true
}

func (o *ExchangeDecl) SetName(v string) {
	o.Name = v
}

func (o *ExchangeDecl) GetType() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.Type
}

func (o *ExchangeDecl) GetTypeOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.Type, true
}

func (o *ExchangeDecl) SetType(v string) {
	o.Type = v
}

func (o ExchangeDecl) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o ExchangeDecl) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Arguments) {
		toSerialize["arguments"] = o.Arguments
	}
	if !IsNil(o.Durable) {
		toSerialize["durable"] = o.Durable
	}
	toSerialize["name"] = o.Name
	toSerialize["type"] = o.Type
	return toSerialize, nil
}

func (o *ExchangeDecl) UnmarshalJSON(data []byte) (err error) {
	requiredProperties := []string{
		"name",
		"type",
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

	varExchangeDecl := _ExchangeDecl{}

	decoder := json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	err = decoder.Decode(&varExchangeDecl)

	if err != nil {
		return err
	}

	*o = ExchangeDecl(varExchangeDecl)

	return err
}

type NullableExchangeDecl struct {
	value *ExchangeDecl
	isSet bool
}

func (v NullableExchangeDecl) Get() *ExchangeDecl {
	return v.value
}

func (v *NullableExchangeDecl) Set(val *ExchangeDecl) {
	v.value = val
	v.isSet = true
}

func (v NullableExchangeDecl) IsSet() bool {
	return v.isSet
}

func (v *NullableExchangeDecl) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableExchangeDecl(val *ExchangeDecl) *NullableExchangeDecl {
	return &NullableExchangeDecl{value: val, isSet: true}
}

func (v NullableExchangeDecl) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableExchangeDecl) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
