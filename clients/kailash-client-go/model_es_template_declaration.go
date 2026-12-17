package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &EsTemplateDeclaration{}

type EsTemplateDeclaration struct {
	Body *string `json:"body,omitempty"`
	Name *string `json:"name,omitempty"`
}

func NewEsTemplateDeclaration() *EsTemplateDeclaration {
	this := EsTemplateDeclaration{}
	return &this
}

func NewEsTemplateDeclarationWithDefaults() *EsTemplateDeclaration {
	this := EsTemplateDeclaration{}
	return &this
}

func (o *EsTemplateDeclaration) GetBody() string {
	if o == nil || IsNil(o.Body) {
		var ret string
		return ret
	}
	return *o.Body
}

func (o *EsTemplateDeclaration) GetBodyOk() (*string, bool) {
	if o == nil || IsNil(o.Body) {
		return nil, false
	}
	return o.Body, true
}

func (o *EsTemplateDeclaration) HasBody() bool {
	if o != nil && !IsNil(o.Body) {
		return true
	}

	return false
}

func (o *EsTemplateDeclaration) SetBody(v string) {
	o.Body = &v
}

func (o *EsTemplateDeclaration) GetName() string {
	if o == nil || IsNil(o.Name) {
		var ret string
		return ret
	}
	return *o.Name
}

func (o *EsTemplateDeclaration) GetNameOk() (*string, bool) {
	if o == nil || IsNil(o.Name) {
		return nil, false
	}
	return o.Name, true
}

func (o *EsTemplateDeclaration) HasName() bool {
	if o != nil && !IsNil(o.Name) {
		return true
	}

	return false
}

func (o *EsTemplateDeclaration) SetName(v string) {
	o.Name = &v
}

func (o EsTemplateDeclaration) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o EsTemplateDeclaration) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Body) {
		toSerialize["body"] = o.Body
	}
	if !IsNil(o.Name) {
		toSerialize["name"] = o.Name
	}
	return toSerialize, nil
}

type NullableEsTemplateDeclaration struct {
	value *EsTemplateDeclaration
	isSet bool
}

func (v NullableEsTemplateDeclaration) Get() *EsTemplateDeclaration {
	return v.value
}

func (v *NullableEsTemplateDeclaration) Set(val *EsTemplateDeclaration) {
	v.value = val
	v.isSet = true
}

func (v NullableEsTemplateDeclaration) IsSet() bool {
	return v.isSet
}

func (v *NullableEsTemplateDeclaration) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableEsTemplateDeclaration(val *EsTemplateDeclaration) *NullableEsTemplateDeclaration {
	return &NullableEsTemplateDeclaration{value: val, isSet: true}
}

func (v NullableEsTemplateDeclaration) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableEsTemplateDeclaration) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
