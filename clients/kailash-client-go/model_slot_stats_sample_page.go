package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &SlotStatsSamplePage{}

type SlotStatsSamplePage struct {
	Items []SlotStatsSample `json:"items,omitempty"`
	Page  *int32            `json:"page,omitempty"`
	Size  *int32            `json:"size,omitempty"`
	Total *int64            `json:"total,omitempty"`
}

func NewSlotStatsSamplePage() *SlotStatsSamplePage {
	this := SlotStatsSamplePage{}
	return &this
}

func NewSlotStatsSamplePageWithDefaults() *SlotStatsSamplePage {
	this := SlotStatsSamplePage{}
	return &this
}

func (o *SlotStatsSamplePage) GetItems() []SlotStatsSample {
	if o == nil || IsNil(o.Items) {
		var ret []SlotStatsSample
		return ret
	}
	return o.Items
}

func (o *SlotStatsSamplePage) GetItemsOk() ([]SlotStatsSample, bool) {
	if o == nil || IsNil(o.Items) {
		return nil, false
	}
	return o.Items, true
}

func (o *SlotStatsSamplePage) HasItems() bool {
	if o != nil && !IsNil(o.Items) {
		return true
	}

	return false
}

func (o *SlotStatsSamplePage) SetItems(v []SlotStatsSample) {
	o.Items = v
}

func (o *SlotStatsSamplePage) GetPage() int32 {
	if o == nil || IsNil(o.Page) {
		var ret int32
		return ret
	}
	return *o.Page
}

func (o *SlotStatsSamplePage) GetPageOk() (*int32, bool) {
	if o == nil || IsNil(o.Page) {
		return nil, false
	}
	return o.Page, true
}

func (o *SlotStatsSamplePage) HasPage() bool {
	if o != nil && !IsNil(o.Page) {
		return true
	}

	return false
}

func (o *SlotStatsSamplePage) SetPage(v int32) {
	o.Page = &v
}

func (o *SlotStatsSamplePage) GetSize() int32 {
	if o == nil || IsNil(o.Size) {
		var ret int32
		return ret
	}
	return *o.Size
}

func (o *SlotStatsSamplePage) GetSizeOk() (*int32, bool) {
	if o == nil || IsNil(o.Size) {
		return nil, false
	}
	return o.Size, true
}

func (o *SlotStatsSamplePage) HasSize() bool {
	if o != nil && !IsNil(o.Size) {
		return true
	}

	return false
}

func (o *SlotStatsSamplePage) SetSize(v int32) {
	o.Size = &v
}

func (o *SlotStatsSamplePage) GetTotal() int64 {
	if o == nil || IsNil(o.Total) {
		var ret int64
		return ret
	}
	return *o.Total
}

func (o *SlotStatsSamplePage) GetTotalOk() (*int64, bool) {
	if o == nil || IsNil(o.Total) {
		return nil, false
	}
	return o.Total, true
}

func (o *SlotStatsSamplePage) HasTotal() bool {
	if o != nil && !IsNil(o.Total) {
		return true
	}

	return false
}

func (o *SlotStatsSamplePage) SetTotal(v int64) {
	o.Total = &v
}

func (o SlotStatsSamplePage) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o SlotStatsSamplePage) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Items) {
		toSerialize["items"] = o.Items
	}
	if !IsNil(o.Page) {
		toSerialize["page"] = o.Page
	}
	if !IsNil(o.Size) {
		toSerialize["size"] = o.Size
	}
	if !IsNil(o.Total) {
		toSerialize["total"] = o.Total
	}
	return toSerialize, nil
}

type NullableSlotStatsSamplePage struct {
	value *SlotStatsSamplePage
	isSet bool
}

func (v NullableSlotStatsSamplePage) Get() *SlotStatsSamplePage {
	return v.value
}

func (v *NullableSlotStatsSamplePage) Set(val *SlotStatsSamplePage) {
	v.value = val
	v.isSet = true
}

func (v NullableSlotStatsSamplePage) IsSet() bool {
	return v.isSet
}

func (v *NullableSlotStatsSamplePage) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableSlotStatsSamplePage(val *SlotStatsSamplePage) *NullableSlotStatsSamplePage {
	return &NullableSlotStatsSamplePage{value: val, isSet: true}
}

func (v NullableSlotStatsSamplePage) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableSlotStatsSamplePage) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
