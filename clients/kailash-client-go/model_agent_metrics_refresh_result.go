package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &AgentMetricsRefreshResult{}

type AgentMetricsRefreshResult struct {
	AgentId     *string `json:"agentId,omitempty"`
	ElapsedMs   *int64  `json:"elapsedMs,omitempty"`
	FamilyCount *int32  `json:"familyCount,omitempty"`
	Outcome     *string `json:"outcome,omitempty"`
	Reason      *string `json:"reason,omitempty"`
}

func NewAgentMetricsRefreshResult() *AgentMetricsRefreshResult {
	this := AgentMetricsRefreshResult{}
	return &this
}

func NewAgentMetricsRefreshResultWithDefaults() *AgentMetricsRefreshResult {
	this := AgentMetricsRefreshResult{}
	return &this
}

func (o *AgentMetricsRefreshResult) GetAgentId() string {
	if o == nil || IsNil(o.AgentId) {
		var ret string
		return ret
	}
	return *o.AgentId
}

func (o *AgentMetricsRefreshResult) GetAgentIdOk() (*string, bool) {
	if o == nil || IsNil(o.AgentId) {
		return nil, false
	}
	return o.AgentId, true
}

func (o *AgentMetricsRefreshResult) HasAgentId() bool {
	if o != nil && !IsNil(o.AgentId) {
		return true
	}

	return false
}

func (o *AgentMetricsRefreshResult) SetAgentId(v string) {
	o.AgentId = &v
}

func (o *AgentMetricsRefreshResult) GetElapsedMs() int64 {
	if o == nil || IsNil(o.ElapsedMs) {
		var ret int64
		return ret
	}
	return *o.ElapsedMs
}

func (o *AgentMetricsRefreshResult) GetElapsedMsOk() (*int64, bool) {
	if o == nil || IsNil(o.ElapsedMs) {
		return nil, false
	}
	return o.ElapsedMs, true
}

func (o *AgentMetricsRefreshResult) HasElapsedMs() bool {
	if o != nil && !IsNil(o.ElapsedMs) {
		return true
	}

	return false
}

func (o *AgentMetricsRefreshResult) SetElapsedMs(v int64) {
	o.ElapsedMs = &v
}

func (o *AgentMetricsRefreshResult) GetFamilyCount() int32 {
	if o == nil || IsNil(o.FamilyCount) {
		var ret int32
		return ret
	}
	return *o.FamilyCount
}

func (o *AgentMetricsRefreshResult) GetFamilyCountOk() (*int32, bool) {
	if o == nil || IsNil(o.FamilyCount) {
		return nil, false
	}
	return o.FamilyCount, true
}

func (o *AgentMetricsRefreshResult) HasFamilyCount() bool {
	if o != nil && !IsNil(o.FamilyCount) {
		return true
	}

	return false
}

func (o *AgentMetricsRefreshResult) SetFamilyCount(v int32) {
	o.FamilyCount = &v
}

func (o *AgentMetricsRefreshResult) GetOutcome() string {
	if o == nil || IsNil(o.Outcome) {
		var ret string
		return ret
	}
	return *o.Outcome
}

func (o *AgentMetricsRefreshResult) GetOutcomeOk() (*string, bool) {
	if o == nil || IsNil(o.Outcome) {
		return nil, false
	}
	return o.Outcome, true
}

func (o *AgentMetricsRefreshResult) HasOutcome() bool {
	if o != nil && !IsNil(o.Outcome) {
		return true
	}

	return false
}

func (o *AgentMetricsRefreshResult) SetOutcome(v string) {
	o.Outcome = &v
}

func (o *AgentMetricsRefreshResult) GetReason() string {
	if o == nil || IsNil(o.Reason) {
		var ret string
		return ret
	}
	return *o.Reason
}

func (o *AgentMetricsRefreshResult) GetReasonOk() (*string, bool) {
	if o == nil || IsNil(o.Reason) {
		return nil, false
	}
	return o.Reason, true
}

func (o *AgentMetricsRefreshResult) HasReason() bool {
	if o != nil && !IsNil(o.Reason) {
		return true
	}

	return false
}

func (o *AgentMetricsRefreshResult) SetReason(v string) {
	o.Reason = &v
}

func (o AgentMetricsRefreshResult) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o AgentMetricsRefreshResult) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.AgentId) {
		toSerialize["agentId"] = o.AgentId
	}
	if !IsNil(o.ElapsedMs) {
		toSerialize["elapsedMs"] = o.ElapsedMs
	}
	if !IsNil(o.FamilyCount) {
		toSerialize["familyCount"] = o.FamilyCount
	}
	if !IsNil(o.Outcome) {
		toSerialize["outcome"] = o.Outcome
	}
	if !IsNil(o.Reason) {
		toSerialize["reason"] = o.Reason
	}
	return toSerialize, nil
}

type NullableAgentMetricsRefreshResult struct {
	value *AgentMetricsRefreshResult
	isSet bool
}

func (v NullableAgentMetricsRefreshResult) Get() *AgentMetricsRefreshResult {
	return v.value
}

func (v *NullableAgentMetricsRefreshResult) Set(val *AgentMetricsRefreshResult) {
	v.value = val
	v.isSet = true
}

func (v NullableAgentMetricsRefreshResult) IsSet() bool {
	return v.isSet
}

func (v *NullableAgentMetricsRefreshResult) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableAgentMetricsRefreshResult(val *AgentMetricsRefreshResult) *NullableAgentMetricsRefreshResult {
	return &NullableAgentMetricsRefreshResult{value: val, isSet: true}
}

func (v NullableAgentMetricsRefreshResult) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableAgentMetricsRefreshResult) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
