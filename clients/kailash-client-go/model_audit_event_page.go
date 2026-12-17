package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &AuditEventPage{}

type AuditEventPage struct {
	Items []AuditEventView `json:"items,omitempty"`
	Page  *int32           `json:"page,omitempty"`
	Size  *int32           `json:"size,omitempty"`
	Total *int64           `json:"total,omitempty"`
}

func NewAuditEventPage() *AuditEventPage {
	this := AuditEventPage{}
	return &this
}

func NewAuditEventPageWithDefaults() *AuditEventPage {
	this := AuditEventPage{}
	return &this
}

func (o *AuditEventPage) GetItems() []AuditEventView {
	if o == nil || IsNil(o.Items) {
		var ret []AuditEventView
		return ret
	}
	return o.Items
}

func (o *AuditEventPage) GetItemsOk() ([]AuditEventView, bool) {
	if o == nil || IsNil(o.Items) {
		return nil, false
	}
	return o.Items, true
}

func (o *AuditEventPage) HasItems() bool {
	if o != nil && !IsNil(o.Items) {
		return true
	}

	return false
}

func (o *AuditEventPage) SetItems(v []AuditEventView) {
	o.Items = v
}

func (o *AuditEventPage) GetPage() int32 {
	if o == nil || IsNil(o.Page) {
		var ret int32
		return ret
	}
	return *o.Page
}

func (o *AuditEventPage) GetPageOk() (*int32, bool) {
	if o == nil || IsNil(o.Page) {
		return nil, false
	}
	return o.Page, true
}

func (o *AuditEventPage) HasPage() bool {
	if o != nil && !IsNil(o.Page) {
		return true
	}

	return false
}

func (o *AuditEventPage) SetPage(v int32) {
	o.Page = &v
}

func (o *AuditEventPage) GetSize() int32 {
	if o == nil || IsNil(o.Size) {
		var ret int32
		return ret
	}
	return *o.Size
}

func (o *AuditEventPage) GetSizeOk() (*int32, bool) {
	if o == nil || IsNil(o.Size) {
		return nil, false
	}
	return o.Size, true
}

func (o *AuditEventPage) HasSize() bool {
	if o != nil && !IsNil(o.Size) {
		return true
	}

	return false
}

func (o *AuditEventPage) SetSize(v int32) {
	o.Size = &v
}

func (o *AuditEventPage) GetTotal() int64 {
	if o == nil || IsNil(o.Total) {
		var ret int64
		return ret
	}
	return *o.Total
}

func (o *AuditEventPage) GetTotalOk() (*int64, bool) {
	if o == nil || IsNil(o.Total) {
		return nil, false
	}
	return o.Total, true
}

func (o *AuditEventPage) HasTotal() bool {
	if o != nil && !IsNil(o.Total) {
		return true
	}

	return false
}

func (o *AuditEventPage) SetTotal(v int64) {
	o.Total = &v
}

func (o AuditEventPage) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o AuditEventPage) ToMap() (map[string]interface{}, error) {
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

type NullableAuditEventPage struct {
	value *AuditEventPage
	isSet bool
}

func (v NullableAuditEventPage) Get() *AuditEventPage {
	return v.value
}

func (v *NullableAuditEventPage) Set(val *AuditEventPage) {
	v.value = val
	v.isSet = true
}

func (v NullableAuditEventPage) IsSet() bool {
	return v.isSet
}

func (v *NullableAuditEventPage) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableAuditEventPage(val *AuditEventPage) *NullableAuditEventPage {
	return &NullableAuditEventPage{value: val, isSet: true}
}

func (v NullableAuditEventPage) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableAuditEventPage) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
