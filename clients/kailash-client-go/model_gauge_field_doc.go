package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &GaugeFieldDoc{}

type GaugeFieldDoc struct {
	Description *string `json:"description,omitempty"`
	Name        *string `json:"name,omitempty"`
}

func NewGaugeFieldDoc() *GaugeFieldDoc {
	this := GaugeFieldDoc{}
	return &this
}

func NewGaugeFieldDocWithDefaults() *GaugeFieldDoc {
	this := GaugeFieldDoc{}
	return &this
}

func (o *GaugeFieldDoc) GetDescription() string {
	if o == nil || IsNil(o.Description) {
		var ret string
		return ret
	}
	return *o.Description
}

func (o *GaugeFieldDoc) GetDescriptionOk() (*string, bool) {
	if o == nil || IsNil(o.Description) {
		return nil, false
	}
	return o.Description, true
}

func (o *GaugeFieldDoc) HasDescription() bool {
	if o != nil && !IsNil(o.Description) {
		return true
	}

	return false
}

func (o *GaugeFieldDoc) SetDescription(v string) {
	o.Description = &v
}

func (o *GaugeFieldDoc) GetName() string {
	if o == nil || IsNil(o.Name) {
		var ret string
		return ret
	}
	return *o.Name
}

func (o *GaugeFieldDoc) GetNameOk() (*string, bool) {
	if o == nil || IsNil(o.Name) {
		return nil, false
	}
	return o.Name, true
}

func (o *GaugeFieldDoc) HasName() bool {
	if o != nil && !IsNil(o.Name) {
		return true
	}

	return false
}

func (o *GaugeFieldDoc) SetName(v string) {
	o.Name = &v
}

func (o GaugeFieldDoc) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o GaugeFieldDoc) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Description) {
		toSerialize["description"] = o.Description
	}
	if !IsNil(o.Name) {
		toSerialize["name"] = o.Name
	}
	return toSerialize, nil
}

type NullableGaugeFieldDoc struct {
	value *GaugeFieldDoc
	isSet bool
}

func (v NullableGaugeFieldDoc) Get() *GaugeFieldDoc {
	return v.value
}

func (v *NullableGaugeFieldDoc) Set(val *GaugeFieldDoc) {
	v.value = val
	v.isSet = true
}

func (v NullableGaugeFieldDoc) IsSet() bool {
	return v.isSet
}

func (v *NullableGaugeFieldDoc) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableGaugeFieldDoc(val *GaugeFieldDoc) *NullableGaugeFieldDoc {
	return &NullableGaugeFieldDoc{value: val, isSet: true}
}

func (v NullableGaugeFieldDoc) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableGaugeFieldDoc) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
