package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &SlotStatsHourlyPage{}

type SlotStatsHourlyPage struct {
	Items []SlotStatsHourly `json:"items,omitempty"`
	Page  *int32            `json:"page,omitempty"`
	Size  *int32            `json:"size,omitempty"`
	Total *int64            `json:"total,omitempty"`
}

func NewSlotStatsHourlyPage() *SlotStatsHourlyPage {
	this := SlotStatsHourlyPage{}
	return &this
}

func NewSlotStatsHourlyPageWithDefaults() *SlotStatsHourlyPage {
	this := SlotStatsHourlyPage{}
	return &this
}

func (o *SlotStatsHourlyPage) GetItems() []SlotStatsHourly {
	if o == nil || IsNil(o.Items) {
		var ret []SlotStatsHourly
		return ret
	}
	return o.Items
}

func (o *SlotStatsHourlyPage) GetItemsOk() ([]SlotStatsHourly, bool) {
	if o == nil || IsNil(o.Items) {
		return nil, false
	}
	return o.Items, true
}

func (o *SlotStatsHourlyPage) HasItems() bool {
	if o != nil && !IsNil(o.Items) {
		return true
	}

	return false
}

func (o *SlotStatsHourlyPage) SetItems(v []SlotStatsHourly) {
	o.Items = v
}

func (o *SlotStatsHourlyPage) GetPage() int32 {
	if o == nil || IsNil(o.Page) {
		var ret int32
		return ret
	}
	return *o.Page
}

func (o *SlotStatsHourlyPage) GetPageOk() (*int32, bool) {
	if o == nil || IsNil(o.Page) {
		return nil, false
	}
	return o.Page, true
}

func (o *SlotStatsHourlyPage) HasPage() bool {
	if o != nil && !IsNil(o.Page) {
		return true
	}

	return false
}

func (o *SlotStatsHourlyPage) SetPage(v int32) {
	o.Page = &v
}

func (o *SlotStatsHourlyPage) GetSize() int32 {
	if o == nil || IsNil(o.Size) {
		var ret int32
		return ret
	}
	return *o.Size
}

func (o *SlotStatsHourlyPage) GetSizeOk() (*int32, bool) {
	if o == nil || IsNil(o.Size) {
		return nil, false
	}
	return o.Size, true
}

func (o *SlotStatsHourlyPage) HasSize() bool {
	if o != nil && !IsNil(o.Size) {
		return true
	}

	return false
}

func (o *SlotStatsHourlyPage) SetSize(v int32) {
	o.Size = &v
}

func (o *SlotStatsHourlyPage) GetTotal() int64 {
	if o == nil || IsNil(o.Total) {
		var ret int64
		return ret
	}
	return *o.Total
}

func (o *SlotStatsHourlyPage) GetTotalOk() (*int64, bool) {
	if o == nil || IsNil(o.Total) {
		return nil, false
	}
	return o.Total, true
}

func (o *SlotStatsHourlyPage) HasTotal() bool {
	if o != nil && !IsNil(o.Total) {
		return true
	}

	return false
}

func (o *SlotStatsHourlyPage) SetTotal(v int64) {
	o.Total = &v
}

func (o SlotStatsHourlyPage) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o SlotStatsHourlyPage) ToMap() (map[string]interface{}, error) {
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

type NullableSlotStatsHourlyPage struct {
	value *SlotStatsHourlyPage
	isSet bool
}

func (v NullableSlotStatsHourlyPage) Get() *SlotStatsHourlyPage {
	return v.value
}

func (v *NullableSlotStatsHourlyPage) Set(val *SlotStatsHourlyPage) {
	v.value = val
	v.isSet = true
}

func (v NullableSlotStatsHourlyPage) IsSet() bool {
	return v.isSet
}

func (v *NullableSlotStatsHourlyPage) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableSlotStatsHourlyPage(val *SlotStatsHourlyPage) *NullableSlotStatsHourlyPage {
	return &NullableSlotStatsHourlyPage{value: val, isSet: true}
}

func (v NullableSlotStatsHourlyPage) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableSlotStatsHourlyPage) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
