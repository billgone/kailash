package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &PagedModelSnapshot{}

type PagedModelSnapshot struct {
	Content []Snapshot    `json:"content,omitempty"`
	Page    *PageMetadata `json:"page,omitempty"`
}

func NewPagedModelSnapshot() *PagedModelSnapshot {
	this := PagedModelSnapshot{}
	return &this
}

func NewPagedModelSnapshotWithDefaults() *PagedModelSnapshot {
	this := PagedModelSnapshot{}
	return &this
}

func (o *PagedModelSnapshot) GetContent() []Snapshot {
	if o == nil || IsNil(o.Content) {
		var ret []Snapshot
		return ret
	}
	return o.Content
}

func (o *PagedModelSnapshot) GetContentOk() ([]Snapshot, bool) {
	if o == nil || IsNil(o.Content) {
		return nil, false
	}
	return o.Content, true
}

func (o *PagedModelSnapshot) HasContent() bool {
	if o != nil && !IsNil(o.Content) {
		return true
	}

	return false
}

func (o *PagedModelSnapshot) SetContent(v []Snapshot) {
	o.Content = v
}

func (o *PagedModelSnapshot) GetPage() PageMetadata {
	if o == nil || IsNil(o.Page) {
		var ret PageMetadata
		return ret
	}
	return *o.Page
}

func (o *PagedModelSnapshot) GetPageOk() (*PageMetadata, bool) {
	if o == nil || IsNil(o.Page) {
		return nil, false
	}
	return o.Page, true
}

func (o *PagedModelSnapshot) HasPage() bool {
	if o != nil && !IsNil(o.Page) {
		return true
	}

	return false
}

func (o *PagedModelSnapshot) SetPage(v PageMetadata) {
	o.Page = &v
}

func (o PagedModelSnapshot) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o PagedModelSnapshot) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Content) {
		toSerialize["content"] = o.Content
	}
	if !IsNil(o.Page) {
		toSerialize["page"] = o.Page
	}
	return toSerialize, nil
}

type NullablePagedModelSnapshot struct {
	value *PagedModelSnapshot
	isSet bool
}

func (v NullablePagedModelSnapshot) Get() *PagedModelSnapshot {
	return v.value
}

func (v *NullablePagedModelSnapshot) Set(val *PagedModelSnapshot) {
	v.value = val
	v.isSet = true
}

func (v NullablePagedModelSnapshot) IsSet() bool {
	return v.isSet
}

func (v *NullablePagedModelSnapshot) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullablePagedModelSnapshot(val *PagedModelSnapshot) *NullablePagedModelSnapshot {
	return &NullablePagedModelSnapshot{value: val, isSet: true}
}

func (v NullablePagedModelSnapshot) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullablePagedModelSnapshot) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
