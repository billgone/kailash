package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &AgentMetricsRefreshResponse{}

type AgentMetricsRefreshResponse struct {
	Failed    *int32                      `json:"failed,omitempty"`
	Results   []AgentMetricsRefreshResult `json:"results,omitempty"`
	Skipped   *int32                      `json:"skipped,omitempty"`
	Succeeded *int32                      `json:"succeeded,omitempty"`
}

func NewAgentMetricsRefreshResponse() *AgentMetricsRefreshResponse {
	this := AgentMetricsRefreshResponse{}
	return &this
}

func NewAgentMetricsRefreshResponseWithDefaults() *AgentMetricsRefreshResponse {
	this := AgentMetricsRefreshResponse{}
	return &this
}

func (o *AgentMetricsRefreshResponse) GetFailed() int32 {
	if o == nil || IsNil(o.Failed) {
		var ret int32
		return ret
	}
	return *o.Failed
}

func (o *AgentMetricsRefreshResponse) GetFailedOk() (*int32, bool) {
	if o == nil || IsNil(o.Failed) {
		return nil, false
	}
	return o.Failed, true
}

func (o *AgentMetricsRefreshResponse) HasFailed() bool {
	if o != nil && !IsNil(o.Failed) {
		return true
	}

	return false
}

func (o *AgentMetricsRefreshResponse) SetFailed(v int32) {
	o.Failed = &v
}

func (o *AgentMetricsRefreshResponse) GetResults() []AgentMetricsRefreshResult {
	if o == nil || IsNil(o.Results) {
		var ret []AgentMetricsRefreshResult
		return ret
	}
	return o.Results
}

func (o *AgentMetricsRefreshResponse) GetResultsOk() ([]AgentMetricsRefreshResult, bool) {
	if o == nil || IsNil(o.Results) {
		return nil, false
	}
	return o.Results, true
}

func (o *AgentMetricsRefreshResponse) HasResults() bool {
	if o != nil && !IsNil(o.Results) {
		return true
	}

	return false
}

func (o *AgentMetricsRefreshResponse) SetResults(v []AgentMetricsRefreshResult) {
	o.Results = v
}

func (o *AgentMetricsRefreshResponse) GetSkipped() int32 {
	if o == nil || IsNil(o.Skipped) {
		var ret int32
		return ret
	}
	return *o.Skipped
}

func (o *AgentMetricsRefreshResponse) GetSkippedOk() (*int32, bool) {
	if o == nil || IsNil(o.Skipped) {
		return nil, false
	}
	return o.Skipped, true
}

func (o *AgentMetricsRefreshResponse) HasSkipped() bool {
	if o != nil && !IsNil(o.Skipped) {
		return true
	}

	return false
}

func (o *AgentMetricsRefreshResponse) SetSkipped(v int32) {
	o.Skipped = &v
}

func (o *AgentMetricsRefreshResponse) GetSucceeded() int32 {
	if o == nil || IsNil(o.Succeeded) {
		var ret int32
		return ret
	}
	return *o.Succeeded
}

func (o *AgentMetricsRefreshResponse) GetSucceededOk() (*int32, bool) {
	if o == nil || IsNil(o.Succeeded) {
		return nil, false
	}
	return o.Succeeded, true
}

func (o *AgentMetricsRefreshResponse) HasSucceeded() bool {
	if o != nil && !IsNil(o.Succeeded) {
		return true
	}

	return false
}

func (o *AgentMetricsRefreshResponse) SetSucceeded(v int32) {
	o.Succeeded = &v
}

func (o AgentMetricsRefreshResponse) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o AgentMetricsRefreshResponse) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Failed) {
		toSerialize["failed"] = o.Failed
	}
	if !IsNil(o.Results) {
		toSerialize["results"] = o.Results
	}
	if !IsNil(o.Skipped) {
		toSerialize["skipped"] = o.Skipped
	}
	if !IsNil(o.Succeeded) {
		toSerialize["succeeded"] = o.Succeeded
	}
	return toSerialize, nil
}

type NullableAgentMetricsRefreshResponse struct {
	value *AgentMetricsRefreshResponse
	isSet bool
}

func (v NullableAgentMetricsRefreshResponse) Get() *AgentMetricsRefreshResponse {
	return v.value
}

func (v *NullableAgentMetricsRefreshResponse) Set(val *AgentMetricsRefreshResponse) {
	v.value = val
	v.isSet = true
}

func (v NullableAgentMetricsRefreshResponse) IsSet() bool {
	return v.isSet
}

func (v *NullableAgentMetricsRefreshResponse) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableAgentMetricsRefreshResponse(val *AgentMetricsRefreshResponse) *NullableAgentMetricsRefreshResponse {
	return &NullableAgentMetricsRefreshResponse{value: val, isSet: true}
}

func (v NullableAgentMetricsRefreshResponse) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableAgentMetricsRefreshResponse) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
