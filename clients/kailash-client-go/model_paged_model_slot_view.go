package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &PagedModelSlotView{}

type PagedModelSlotView struct {
	Content []SlotView    `json:"content,omitempty"`
	Page    *PageMetadata `json:"page,omitempty"`
}

func NewPagedModelSlotView() *PagedModelSlotView {
	this := PagedModelSlotView{}
	return &this
}

func NewPagedModelSlotViewWithDefaults() *PagedModelSlotView {
	this := PagedModelSlotView{}
	return &this
}

func (o *PagedModelSlotView) GetContent() []SlotView {
	if o == nil || IsNil(o.Content) {
		var ret []SlotView
		return ret
	}
	return o.Content
}

func (o *PagedModelSlotView) GetContentOk() ([]SlotView, bool) {
	if o == nil || IsNil(o.Content) {
		return nil, false
	}
	return o.Content, true
}

func (o *PagedModelSlotView) HasContent() bool {
	if o != nil && !IsNil(o.Content) {
		return true
	}

	return false
}

func (o *PagedModelSlotView) SetContent(v []SlotView) {
	o.Content = v
}

func (o *PagedModelSlotView) GetPage() PageMetadata {
	if o == nil || IsNil(o.Page) {
		var ret PageMetadata
		return ret
	}
	return *o.Page
}

func (o *PagedModelSlotView) GetPageOk() (*PageMetadata, bool) {
	if o == nil || IsNil(o.Page) {
		return nil, false
	}
	return o.Page, true
}

func (o *PagedModelSlotView) HasPage() bool {
	if o != nil && !IsNil(o.Page) {
		return true
	}

	return false
}

func (o *PagedModelSlotView) SetPage(v PageMetadata) {
	o.Page = &v
}

func (o PagedModelSlotView) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o PagedModelSlotView) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Content) {
		toSerialize["content"] = o.Content
	}
	if !IsNil(o.Page) {
		toSerialize["page"] = o.Page
	}
	return toSerialize, nil
}

type NullablePagedModelSlotView struct {
	value *PagedModelSlotView
	isSet bool
}

func (v NullablePagedModelSlotView) Get() *PagedModelSlotView {
	return v.value
}

func (v *NullablePagedModelSlotView) Set(val *PagedModelSlotView) {
	v.value = val
	v.isSet = true
}

func (v NullablePagedModelSlotView) IsSet() bool {
	return v.isSet
}

func (v *NullablePagedModelSlotView) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullablePagedModelSlotView(val *PagedModelSlotView) *NullablePagedModelSlotView {
	return &NullablePagedModelSlotView{value: val, isSet: true}
}

func (v NullablePagedModelSlotView) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullablePagedModelSlotView) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
