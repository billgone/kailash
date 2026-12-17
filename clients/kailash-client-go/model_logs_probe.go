package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &LogsProbe{}

type LogsProbe struct {
	Entries []map[string]interface{} `json:"entries,omitempty"`
	Page    *int32                   `json:"page,omitempty"`
	Size    *int32                   `json:"size,omitempty"`
	SlotId  *string                  `json:"slotId,omitempty"`
	Total   *int64                   `json:"total,omitempty"`
}

func NewLogsProbe() *LogsProbe {
	this := LogsProbe{}
	return &this
}

func NewLogsProbeWithDefaults() *LogsProbe {
	this := LogsProbe{}
	return &this
}

func (o *LogsProbe) GetEntries() []map[string]interface{} {
	if o == nil || IsNil(o.Entries) {
		var ret []map[string]interface{}
		return ret
	}
	return o.Entries
}

func (o *LogsProbe) GetEntriesOk() ([]map[string]interface{}, bool) {
	if o == nil || IsNil(o.Entries) {
		return nil, false
	}
	return o.Entries, true
}

func (o *LogsProbe) HasEntries() bool {
	if o != nil && !IsNil(o.Entries) {
		return true
	}

	return false
}

func (o *LogsProbe) SetEntries(v []map[string]interface{}) {
	o.Entries = v
}

func (o *LogsProbe) GetPage() int32 {
	if o == nil || IsNil(o.Page) {
		var ret int32
		return ret
	}
	return *o.Page
}

func (o *LogsProbe) GetPageOk() (*int32, bool) {
	if o == nil || IsNil(o.Page) {
		return nil, false
	}
	return o.Page, true
}

func (o *LogsProbe) HasPage() bool {
	if o != nil && !IsNil(o.Page) {
		return true
	}

	return false
}

func (o *LogsProbe) SetPage(v int32) {
	o.Page = &v
}

func (o *LogsProbe) GetSize() int32 {
	if o == nil || IsNil(o.Size) {
		var ret int32
		return ret
	}
	return *o.Size
}

func (o *LogsProbe) GetSizeOk() (*int32, bool) {
	if o == nil || IsNil(o.Size) {
		return nil, false
	}
	return o.Size, true
}

func (o *LogsProbe) HasSize() bool {
	if o != nil && !IsNil(o.Size) {
		return true
	}

	return false
}

func (o *LogsProbe) SetSize(v int32) {
	o.Size = &v
}

func (o *LogsProbe) GetSlotId() string {
	if o == nil || IsNil(o.SlotId) {
		var ret string
		return ret
	}
	return *o.SlotId
}

func (o *LogsProbe) GetSlotIdOk() (*string, bool) {
	if o == nil || IsNil(o.SlotId) {
		return nil, false
	}
	return o.SlotId, true
}

func (o *LogsProbe) HasSlotId() bool {
	if o != nil && !IsNil(o.SlotId) {
		return true
	}

	return false
}

func (o *LogsProbe) SetSlotId(v string) {
	o.SlotId = &v
}

func (o *LogsProbe) GetTotal() int64 {
	if o == nil || IsNil(o.Total) {
		var ret int64
		return ret
	}
	return *o.Total
}

func (o *LogsProbe) GetTotalOk() (*int64, bool) {
	if o == nil || IsNil(o.Total) {
		return nil, false
	}
	return o.Total, true
}

func (o *LogsProbe) HasTotal() bool {
	if o != nil && !IsNil(o.Total) {
		return true
	}

	return false
}

func (o *LogsProbe) SetTotal(v int64) {
	o.Total = &v
}

func (o LogsProbe) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o LogsProbe) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Entries) {
		toSerialize["entries"] = o.Entries
	}
	if !IsNil(o.Page) {
		toSerialize["page"] = o.Page
	}
	if !IsNil(o.Size) {
		toSerialize["size"] = o.Size
	}
	if !IsNil(o.SlotId) {
		toSerialize["slotId"] = o.SlotId
	}
	if !IsNil(o.Total) {
		toSerialize["total"] = o.Total
	}
	return toSerialize, nil
}

type NullableLogsProbe struct {
	value *LogsProbe
	isSet bool
}

func (v NullableLogsProbe) Get() *LogsProbe {
	return v.value
}

func (v *NullableLogsProbe) Set(val *LogsProbe) {
	v.value = val
	v.isSet = true
}

func (v NullableLogsProbe) IsSet() bool {
	return v.isSet
}

func (v *NullableLogsProbe) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableLogsProbe(val *LogsProbe) *NullableLogsProbe {
	return &NullableLogsProbe{value: val, isSet: true}
}

func (v NullableLogsProbe) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableLogsProbe) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
