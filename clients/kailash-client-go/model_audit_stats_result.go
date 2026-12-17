package kailashclient

import (
	"encoding/json"
	"time"
)

var _ MappedNullable = &AuditStatsResult{}

type AuditStatsResult struct {
	From        *time.Time        `json:"from,omitempty"`
	Granularity *string           `json:"granularity,omitempty"`
	GroupBy     *string           `json:"groupBy,omitempty"`
	Groups      []AuditStatsGroup `json:"groups,omitempty"`
	To          *time.Time        `json:"to,omitempty"`
}

func NewAuditStatsResult() *AuditStatsResult {
	this := AuditStatsResult{}
	return &this
}

func NewAuditStatsResultWithDefaults() *AuditStatsResult {
	this := AuditStatsResult{}
	return &this
}

func (o *AuditStatsResult) GetFrom() time.Time {
	if o == nil || IsNil(o.From) {
		var ret time.Time
		return ret
	}
	return *o.From
}

func (o *AuditStatsResult) GetFromOk() (*time.Time, bool) {
	if o == nil || IsNil(o.From) {
		return nil, false
	}
	return o.From, true
}

func (o *AuditStatsResult) HasFrom() bool {
	if o != nil && !IsNil(o.From) {
		return true
	}

	return false
}

func (o *AuditStatsResult) SetFrom(v time.Time) {
	o.From = &v
}

func (o *AuditStatsResult) GetGranularity() string {
	if o == nil || IsNil(o.Granularity) {
		var ret string
		return ret
	}
	return *o.Granularity
}

func (o *AuditStatsResult) GetGranularityOk() (*string, bool) {
	if o == nil || IsNil(o.Granularity) {
		return nil, false
	}
	return o.Granularity, true
}

func (o *AuditStatsResult) HasGranularity() bool {
	if o != nil && !IsNil(o.Granularity) {
		return true
	}

	return false
}

func (o *AuditStatsResult) SetGranularity(v string) {
	o.Granularity = &v
}

func (o *AuditStatsResult) GetGroupBy() string {
	if o == nil || IsNil(o.GroupBy) {
		var ret string
		return ret
	}
	return *o.GroupBy
}

func (o *AuditStatsResult) GetGroupByOk() (*string, bool) {
	if o == nil || IsNil(o.GroupBy) {
		return nil, false
	}
	return o.GroupBy, true
}

func (o *AuditStatsResult) HasGroupBy() bool {
	if o != nil && !IsNil(o.GroupBy) {
		return true
	}

	return false
}

func (o *AuditStatsResult) SetGroupBy(v string) {
	o.GroupBy = &v
}

func (o *AuditStatsResult) GetGroups() []AuditStatsGroup {
	if o == nil || IsNil(o.Groups) {
		var ret []AuditStatsGroup
		return ret
	}
	return o.Groups
}

func (o *AuditStatsResult) GetGroupsOk() ([]AuditStatsGroup, bool) {
	if o == nil || IsNil(o.Groups) {
		return nil, false
	}
	return o.Groups, true
}

func (o *AuditStatsResult) HasGroups() bool {
	if o != nil && !IsNil(o.Groups) {
		return true
	}

	return false
}

func (o *AuditStatsResult) SetGroups(v []AuditStatsGroup) {
	o.Groups = v
}

func (o *AuditStatsResult) GetTo() time.Time {
	if o == nil || IsNil(o.To) {
		var ret time.Time
		return ret
	}
	return *o.To
}

func (o *AuditStatsResult) GetToOk() (*time.Time, bool) {
	if o == nil || IsNil(o.To) {
		return nil, false
	}
	return o.To, true
}

func (o *AuditStatsResult) HasTo() bool {
	if o != nil && !IsNil(o.To) {
		return true
	}

	return false
}

func (o *AuditStatsResult) SetTo(v time.Time) {
	o.To = &v
}

func (o AuditStatsResult) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o AuditStatsResult) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.From) {
		toSerialize["from"] = o.From
	}
	if !IsNil(o.Granularity) {
		toSerialize["granularity"] = o.Granularity
	}
	if !IsNil(o.GroupBy) {
		toSerialize["groupBy"] = o.GroupBy
	}
	if !IsNil(o.Groups) {
		toSerialize["groups"] = o.Groups
	}
	if !IsNil(o.To) {
		toSerialize["to"] = o.To
	}
	return toSerialize, nil
}

type NullableAuditStatsResult struct {
	value *AuditStatsResult
	isSet bool
}

func (v NullableAuditStatsResult) Get() *AuditStatsResult {
	return v.value
}

func (v *NullableAuditStatsResult) Set(val *AuditStatsResult) {
	v.value = val
	v.isSet = true
}

func (v NullableAuditStatsResult) IsSet() bool {
	return v.isSet
}

func (v *NullableAuditStatsResult) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableAuditStatsResult(val *AuditStatsResult) *NullableAuditStatsResult {
	return &NullableAuditStatsResult{value: val, isSet: true}
}

func (v NullableAuditStatsResult) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableAuditStatsResult) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
