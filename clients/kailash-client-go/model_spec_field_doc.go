package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &SpecFieldDoc{}

type SpecFieldDoc struct {
	Description *string `json:"description,omitempty"`
	JsonType    *string `json:"jsonType,omitempty"`
	Name        *string `json:"name,omitempty"`
	Required    *bool   `json:"required,omitempty"`
}

func NewSpecFieldDoc() *SpecFieldDoc {
	this := SpecFieldDoc{}
	return &this
}

func NewSpecFieldDocWithDefaults() *SpecFieldDoc {
	this := SpecFieldDoc{}
	return &this
}

func (o *SpecFieldDoc) GetDescription() string {
	if o == nil || IsNil(o.Description) {
		var ret string
		return ret
	}
	return *o.Description
}

func (o *SpecFieldDoc) GetDescriptionOk() (*string, bool) {
	if o == nil || IsNil(o.Description) {
		return nil, false
	}
	return o.Description, true
}

func (o *SpecFieldDoc) HasDescription() bool {
	if o != nil && !IsNil(o.Description) {
		return true
	}

	return false
}

func (o *SpecFieldDoc) SetDescription(v string) {
	o.Description = &v
}

func (o *SpecFieldDoc) GetJsonType() string {
	if o == nil || IsNil(o.JsonType) {
		var ret string
		return ret
	}
	return *o.JsonType
}

func (o *SpecFieldDoc) GetJsonTypeOk() (*string, bool) {
	if o == nil || IsNil(o.JsonType) {
		return nil, false
	}
	return o.JsonType, true
}

func (o *SpecFieldDoc) HasJsonType() bool {
	if o != nil && !IsNil(o.JsonType) {
		return true
	}

	return false
}

func (o *SpecFieldDoc) SetJsonType(v string) {
	o.JsonType = &v
}

func (o *SpecFieldDoc) GetName() string {
	if o == nil || IsNil(o.Name) {
		var ret string
		return ret
	}
	return *o.Name
}

func (o *SpecFieldDoc) GetNameOk() (*string, bool) {
	if o == nil || IsNil(o.Name) {
		return nil, false
	}
	return o.Name, true
}

func (o *SpecFieldDoc) HasName() bool {
	if o != nil && !IsNil(o.Name) {
		return true
	}

	return false
}

func (o *SpecFieldDoc) SetName(v string) {
	o.Name = &v
}

func (o *SpecFieldDoc) GetRequired() bool {
	if o == nil || IsNil(o.Required) {
		var ret bool
		return ret
	}
	return *o.Required
}

func (o *SpecFieldDoc) GetRequiredOk() (*bool, bool) {
	if o == nil || IsNil(o.Required) {
		return nil, false
	}
	return o.Required, true
}

func (o *SpecFieldDoc) HasRequired() bool {
	if o != nil && !IsNil(o.Required) {
		return true
	}

	return false
}

func (o *SpecFieldDoc) SetRequired(v bool) {
	o.Required = &v
}

func (o SpecFieldDoc) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o SpecFieldDoc) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Description) {
		toSerialize["description"] = o.Description
	}
	if !IsNil(o.JsonType) {
		toSerialize["jsonType"] = o.JsonType
	}
	if !IsNil(o.Name) {
		toSerialize["name"] = o.Name
	}
	if !IsNil(o.Required) {
		toSerialize["required"] = o.Required
	}
	return toSerialize, nil
}

type NullableSpecFieldDoc struct {
	value *SpecFieldDoc
	isSet bool
}

func (v NullableSpecFieldDoc) Get() *SpecFieldDoc {
	return v.value
}

func (v *NullableSpecFieldDoc) Set(val *SpecFieldDoc) {
	v.value = val
	v.isSet = true
}

func (v NullableSpecFieldDoc) IsSet() bool {
	return v.isSet
}

func (v *NullableSpecFieldDoc) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableSpecFieldDoc(val *SpecFieldDoc) *NullableSpecFieldDoc {
	return &NullableSpecFieldDoc{value: val, isSet: true}
}

func (v NullableSpecFieldDoc) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableSpecFieldDoc) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
