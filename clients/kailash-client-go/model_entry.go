package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &Entry{}

type Entry struct {
	Content     *string `json:"content,omitempty"`
	ContentType *string `json:"contentType,omitempty"`
	ObjectKey   *string `json:"objectKey,omitempty"`
}

func NewEntry() *Entry {
	this := Entry{}
	return &this
}

func NewEntryWithDefaults() *Entry {
	this := Entry{}
	return &this
}

func (o *Entry) GetContent() string {
	if o == nil || IsNil(o.Content) {
		var ret string
		return ret
	}
	return *o.Content
}

func (o *Entry) GetContentOk() (*string, bool) {
	if o == nil || IsNil(o.Content) {
		return nil, false
	}
	return o.Content, true
}

func (o *Entry) HasContent() bool {
	if o != nil && !IsNil(o.Content) {
		return true
	}

	return false
}

func (o *Entry) SetContent(v string) {
	o.Content = &v
}

func (o *Entry) GetContentType() string {
	if o == nil || IsNil(o.ContentType) {
		var ret string
		return ret
	}
	return *o.ContentType
}

func (o *Entry) GetContentTypeOk() (*string, bool) {
	if o == nil || IsNil(o.ContentType) {
		return nil, false
	}
	return o.ContentType, true
}

func (o *Entry) HasContentType() bool {
	if o != nil && !IsNil(o.ContentType) {
		return true
	}

	return false
}

func (o *Entry) SetContentType(v string) {
	o.ContentType = &v
}

func (o *Entry) GetObjectKey() string {
	if o == nil || IsNil(o.ObjectKey) {
		var ret string
		return ret
	}
	return *o.ObjectKey
}

func (o *Entry) GetObjectKeyOk() (*string, bool) {
	if o == nil || IsNil(o.ObjectKey) {
		return nil, false
	}
	return o.ObjectKey, true
}

func (o *Entry) HasObjectKey() bool {
	if o != nil && !IsNil(o.ObjectKey) {
		return true
	}

	return false
}

func (o *Entry) SetObjectKey(v string) {
	o.ObjectKey = &v
}

func (o Entry) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o Entry) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Content) {
		toSerialize["content"] = o.Content
	}
	if !IsNil(o.ContentType) {
		toSerialize["contentType"] = o.ContentType
	}
	if !IsNil(o.ObjectKey) {
		toSerialize["objectKey"] = o.ObjectKey
	}
	return toSerialize, nil
}

type NullableEntry struct {
	value *Entry
	isSet bool
}

func (v NullableEntry) Get() *Entry {
	return v.value
}

func (v *NullableEntry) Set(val *Entry) {
	v.value = val
	v.isSet = true
}

func (v NullableEntry) IsSet() bool {
	return v.isSet
}

func (v *NullableEntry) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableEntry(val *Entry) *NullableEntry {
	return &NullableEntry{value: val, isSet: true}
}

func (v NullableEntry) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableEntry) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
