package kailashclient

import (
	"bytes"
	"encoding/json"
	"fmt"
)

var _ MappedNullable = &QueueDecl{}

type QueueDecl struct {
	Arguments  map[string]map[string]interface{} `json:"arguments,omitempty"`
	AutoDelete *bool                             `json:"autoDelete,omitempty"`
	Durable    *bool                             `json:"durable,omitempty"`
	Exclusive  *bool                             `json:"exclusive,omitempty"`
	Name       string                            `json:"name"`
}

type _QueueDecl QueueDecl

func NewQueueDecl(name string) *QueueDecl {
	this := QueueDecl{}
	this.Name = name
	return &this
}

func NewQueueDeclWithDefaults() *QueueDecl {
	this := QueueDecl{}
	return &this
}

func (o *QueueDecl) GetArguments() map[string]map[string]interface{} {
	if o == nil || IsNil(o.Arguments) {
		var ret map[string]map[string]interface{}
		return ret
	}
	return o.Arguments
}

func (o *QueueDecl) GetArgumentsOk() (map[string]map[string]interface{}, bool) {
	if o == nil || IsNil(o.Arguments) {
		return map[string]map[string]interface{}{}, false
	}
	return o.Arguments, true
}

func (o *QueueDecl) HasArguments() bool {
	if o != nil && !IsNil(o.Arguments) {
		return true
	}

	return false
}

func (o *QueueDecl) SetArguments(v map[string]map[string]interface{}) {
	o.Arguments = v
}

func (o *QueueDecl) GetAutoDelete() bool {
	if o == nil || IsNil(o.AutoDelete) {
		var ret bool
		return ret
	}
	return *o.AutoDelete
}

func (o *QueueDecl) GetAutoDeleteOk() (*bool, bool) {
	if o == nil || IsNil(o.AutoDelete) {
		return nil, false
	}
	return o.AutoDelete, true
}

func (o *QueueDecl) HasAutoDelete() bool {
	if o != nil && !IsNil(o.AutoDelete) {
		return true
	}

	return false
}

func (o *QueueDecl) SetAutoDelete(v bool) {
	o.AutoDelete = &v
}

func (o *QueueDecl) GetDurable() bool {
	if o == nil || IsNil(o.Durable) {
		var ret bool
		return ret
	}
	return *o.Durable
}

func (o *QueueDecl) GetDurableOk() (*bool, bool) {
	if o == nil || IsNil(o.Durable) {
		return nil, false
	}
	return o.Durable, true
}

func (o *QueueDecl) HasDurable() bool {
	if o != nil && !IsNil(o.Durable) {
		return true
	}

	return false
}

func (o *QueueDecl) SetDurable(v bool) {
	o.Durable = &v
}

func (o *QueueDecl) GetExclusive() bool {
	if o == nil || IsNil(o.Exclusive) {
		var ret bool
		return ret
	}
	return *o.Exclusive
}

func (o *QueueDecl) GetExclusiveOk() (*bool, bool) {
	if o == nil || IsNil(o.Exclusive) {
		return nil, false
	}
	return o.Exclusive, true
}

func (o *QueueDecl) HasExclusive() bool {
	if o != nil && !IsNil(o.Exclusive) {
		return true
	}

	return false
}

func (o *QueueDecl) SetExclusive(v bool) {
	o.Exclusive = &v
}

func (o *QueueDecl) GetName() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.Name
}

func (o *QueueDecl) GetNameOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.Name, true
}

func (o *QueueDecl) SetName(v string) {
	o.Name = v
}

func (o QueueDecl) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o QueueDecl) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Arguments) {
		toSerialize["arguments"] = o.Arguments
	}
	if !IsNil(o.AutoDelete) {
		toSerialize["autoDelete"] = o.AutoDelete
	}
	if !IsNil(o.Durable) {
		toSerialize["durable"] = o.Durable
	}
	if !IsNil(o.Exclusive) {
		toSerialize["exclusive"] = o.Exclusive
	}
	toSerialize["name"] = o.Name
	return toSerialize, nil
}

func (o *QueueDecl) UnmarshalJSON(data []byte) (err error) {
	requiredProperties := []string{
		"name",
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

	varQueueDecl := _QueueDecl{}

	decoder := json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	err = decoder.Decode(&varQueueDecl)

	if err != nil {
		return err
	}

	*o = QueueDecl(varQueueDecl)

	return err
}

type NullableQueueDecl struct {
	value *QueueDecl
	isSet bool
}

func (v NullableQueueDecl) Get() *QueueDecl {
	return v.value
}

func (v *NullableQueueDecl) Set(val *QueueDecl) {
	v.value = val
	v.isSet = true
}

func (v NullableQueueDecl) IsSet() bool {
	return v.isSet
}

func (v *NullableQueueDecl) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableQueueDecl(val *QueueDecl) *NullableQueueDecl {
	return &NullableQueueDecl{value: val, isSet: true}
}

func (v NullableQueueDecl) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableQueueDecl) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
