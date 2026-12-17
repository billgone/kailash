package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &UsageSummaryPage{}

type UsageSummaryPage struct {
	Items []UsageSummaryView `json:"items,omitempty"`
	Page  *int32             `json:"page,omitempty"`
	Size  *int32             `json:"size,omitempty"`
	Total *int64             `json:"total,omitempty"`
}

func NewUsageSummaryPage() *UsageSummaryPage {
	this := UsageSummaryPage{}
	return &this
}

func NewUsageSummaryPageWithDefaults() *UsageSummaryPage {
	this := UsageSummaryPage{}
	return &this
}

func (o *UsageSummaryPage) GetItems() []UsageSummaryView {
	if o == nil || IsNil(o.Items) {
		var ret []UsageSummaryView
		return ret
	}
	return o.Items
}

func (o *UsageSummaryPage) GetItemsOk() ([]UsageSummaryView, bool) {
	if o == nil || IsNil(o.Items) {
		return nil, false
	}
	return o.Items, true
}

func (o *UsageSummaryPage) HasItems() bool {
	if o != nil && !IsNil(o.Items) {
		return true
	}

	return false
}

func (o *UsageSummaryPage) SetItems(v []UsageSummaryView) {
	o.Items = v
}

func (o *UsageSummaryPage) GetPage() int32 {
	if o == nil || IsNil(o.Page) {
		var ret int32
		return ret
	}
	return *o.Page
}

func (o *UsageSummaryPage) GetPageOk() (*int32, bool) {
	if o == nil || IsNil(o.Page) {
		return nil, false
	}
	return o.Page, true
}

func (o *UsageSummaryPage) HasPage() bool {
	if o != nil && !IsNil(o.Page) {
		return true
	}

	return false
}

func (o *UsageSummaryPage) SetPage(v int32) {
	o.Page = &v
}

func (o *UsageSummaryPage) GetSize() int32 {
	if o == nil || IsNil(o.Size) {
		var ret int32
		return ret
	}
	return *o.Size
}

func (o *UsageSummaryPage) GetSizeOk() (*int32, bool) {
	if o == nil || IsNil(o.Size) {
		return nil, false
	}
	return o.Size, true
}

func (o *UsageSummaryPage) HasSize() bool {
	if o != nil && !IsNil(o.Size) {
		return true
	}

	return false
}

func (o *UsageSummaryPage) SetSize(v int32) {
	o.Size = &v
}

func (o *UsageSummaryPage) GetTotal() int64 {
	if o == nil || IsNil(o.Total) {
		var ret int64
		return ret
	}
	return *o.Total
}

func (o *UsageSummaryPage) GetTotalOk() (*int64, bool) {
	if o == nil || IsNil(o.Total) {
		return nil, false
	}
	return o.Total, true
}

func (o *UsageSummaryPage) HasTotal() bool {
	if o != nil && !IsNil(o.Total) {
		return true
	}

	return false
}

func (o *UsageSummaryPage) SetTotal(v int64) {
	o.Total = &v
}

func (o UsageSummaryPage) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o UsageSummaryPage) ToMap() (map[string]interface{}, error) {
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

type NullableUsageSummaryPage struct {
	value *UsageSummaryPage
	isSet bool
}

func (v NullableUsageSummaryPage) Get() *UsageSummaryPage {
	return v.value
}

func (v *NullableUsageSummaryPage) Set(val *UsageSummaryPage) {
	v.value = val
	v.isSet = true
}

func (v NullableUsageSummaryPage) IsSet() bool {
	return v.isSet
}

func (v *NullableUsageSummaryPage) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableUsageSummaryPage(val *UsageSummaryPage) *NullableUsageSummaryPage {
	return &NullableUsageSummaryPage{value: val, isSet: true}
}

func (v NullableUsageSummaryPage) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableUsageSummaryPage) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
