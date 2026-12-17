package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &PageMetadata{}

type PageMetadata struct {
	Number        *int64 `json:"number,omitempty"`
	Size          *int64 `json:"size,omitempty"`
	TotalElements *int64 `json:"totalElements,omitempty"`
	TotalPages    *int64 `json:"totalPages,omitempty"`
}

func NewPageMetadata() *PageMetadata {
	this := PageMetadata{}
	return &this
}

func NewPageMetadataWithDefaults() *PageMetadata {
	this := PageMetadata{}
	return &this
}

func (o *PageMetadata) GetNumber() int64 {
	if o == nil || IsNil(o.Number) {
		var ret int64
		return ret
	}
	return *o.Number
}

func (o *PageMetadata) GetNumberOk() (*int64, bool) {
	if o == nil || IsNil(o.Number) {
		return nil, false
	}
	return o.Number, true
}

func (o *PageMetadata) HasNumber() bool {
	if o != nil && !IsNil(o.Number) {
		return true
	}

	return false
}

func (o *PageMetadata) SetNumber(v int64) {
	o.Number = &v
}

func (o *PageMetadata) GetSize() int64 {
	if o == nil || IsNil(o.Size) {
		var ret int64
		return ret
	}
	return *o.Size
}

func (o *PageMetadata) GetSizeOk() (*int64, bool) {
	if o == nil || IsNil(o.Size) {
		return nil, false
	}
	return o.Size, true
}

func (o *PageMetadata) HasSize() bool {
	if o != nil && !IsNil(o.Size) {
		return true
	}

	return false
}

func (o *PageMetadata) SetSize(v int64) {
	o.Size = &v
}

func (o *PageMetadata) GetTotalElements() int64 {
	if o == nil || IsNil(o.TotalElements) {
		var ret int64
		return ret
	}
	return *o.TotalElements
}

func (o *PageMetadata) GetTotalElementsOk() (*int64, bool) {
	if o == nil || IsNil(o.TotalElements) {
		return nil, false
	}
	return o.TotalElements, true
}

func (o *PageMetadata) HasTotalElements() bool {
	if o != nil && !IsNil(o.TotalElements) {
		return true
	}

	return false
}

func (o *PageMetadata) SetTotalElements(v int64) {
	o.TotalElements = &v
}

func (o *PageMetadata) GetTotalPages() int64 {
	if o == nil || IsNil(o.TotalPages) {
		var ret int64
		return ret
	}
	return *o.TotalPages
}

func (o *PageMetadata) GetTotalPagesOk() (*int64, bool) {
	if o == nil || IsNil(o.TotalPages) {
		return nil, false
	}
	return o.TotalPages, true
}

func (o *PageMetadata) HasTotalPages() bool {
	if o != nil && !IsNil(o.TotalPages) {
		return true
	}

	return false
}

func (o *PageMetadata) SetTotalPages(v int64) {
	o.TotalPages = &v
}

func (o PageMetadata) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o PageMetadata) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Number) {
		toSerialize["number"] = o.Number
	}
	if !IsNil(o.Size) {
		toSerialize["size"] = o.Size
	}
	if !IsNil(o.TotalElements) {
		toSerialize["totalElements"] = o.TotalElements
	}
	if !IsNil(o.TotalPages) {
		toSerialize["totalPages"] = o.TotalPages
	}
	return toSerialize, nil
}

type NullablePageMetadata struct {
	value *PageMetadata
	isSet bool
}

func (v NullablePageMetadata) Get() *PageMetadata {
	return v.value
}

func (v *NullablePageMetadata) Set(val *PageMetadata) {
	v.value = val
	v.isSet = true
}

func (v NullablePageMetadata) IsSet() bool {
	return v.isSet
}

func (v *NullablePageMetadata) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullablePageMetadata(val *PageMetadata) *NullablePageMetadata {
	return &NullablePageMetadata{value: val, isSet: true}
}

func (v NullablePageMetadata) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullablePageMetadata) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
