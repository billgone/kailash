package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &PgPoolInstanceView{}

type PgPoolInstanceView struct {
	Capacity          *int32           `json:"capacity,omitempty"`
	InstanceName      *string          `json:"instanceName,omitempty"`
	LastError         *string          `json:"lastError,omitempty"`
	OldestWaitSeconds *float64         `json:"oldestWaitSeconds,omitempty"`
	PoolCapacity      *int32           `json:"poolCapacity,omitempty"`
	StateCounts       map[string]int64 `json:"stateCounts,omitempty"`
}

func NewPgPoolInstanceView() *PgPoolInstanceView {
	this := PgPoolInstanceView{}
	return &this
}

func NewPgPoolInstanceViewWithDefaults() *PgPoolInstanceView {
	this := PgPoolInstanceView{}
	return &this
}

func (o *PgPoolInstanceView) GetCapacity() int32 {
	if o == nil || IsNil(o.Capacity) {
		var ret int32
		return ret
	}
	return *o.Capacity
}

func (o *PgPoolInstanceView) GetCapacityOk() (*int32, bool) {
	if o == nil || IsNil(o.Capacity) {
		return nil, false
	}
	return o.Capacity, true
}

func (o *PgPoolInstanceView) HasCapacity() bool {
	if o != nil && !IsNil(o.Capacity) {
		return true
	}

	return false
}

func (o *PgPoolInstanceView) SetCapacity(v int32) {
	o.Capacity = &v
}

func (o *PgPoolInstanceView) GetInstanceName() string {
	if o == nil || IsNil(o.InstanceName) {
		var ret string
		return ret
	}
	return *o.InstanceName
}

func (o *PgPoolInstanceView) GetInstanceNameOk() (*string, bool) {
	if o == nil || IsNil(o.InstanceName) {
		return nil, false
	}
	return o.InstanceName, true
}

func (o *PgPoolInstanceView) HasInstanceName() bool {
	if o != nil && !IsNil(o.InstanceName) {
		return true
	}

	return false
}

func (o *PgPoolInstanceView) SetInstanceName(v string) {
	o.InstanceName = &v
}

func (o *PgPoolInstanceView) GetLastError() string {
	if o == nil || IsNil(o.LastError) {
		var ret string
		return ret
	}
	return *o.LastError
}

func (o *PgPoolInstanceView) GetLastErrorOk() (*string, bool) {
	if o == nil || IsNil(o.LastError) {
		return nil, false
	}
	return o.LastError, true
}

func (o *PgPoolInstanceView) HasLastError() bool {
	if o != nil && !IsNil(o.LastError) {
		return true
	}

	return false
}

func (o *PgPoolInstanceView) SetLastError(v string) {
	o.LastError = &v
}

func (o *PgPoolInstanceView) GetOldestWaitSeconds() float64 {
	if o == nil || IsNil(o.OldestWaitSeconds) {
		var ret float64
		return ret
	}
	return *o.OldestWaitSeconds
}

func (o *PgPoolInstanceView) GetOldestWaitSecondsOk() (*float64, bool) {
	if o == nil || IsNil(o.OldestWaitSeconds) {
		return nil, false
	}
	return o.OldestWaitSeconds, true
}

func (o *PgPoolInstanceView) HasOldestWaitSeconds() bool {
	if o != nil && !IsNil(o.OldestWaitSeconds) {
		return true
	}

	return false
}

func (o *PgPoolInstanceView) SetOldestWaitSeconds(v float64) {
	o.OldestWaitSeconds = &v
}

func (o *PgPoolInstanceView) GetPoolCapacity() int32 {
	if o == nil || IsNil(o.PoolCapacity) {
		var ret int32
		return ret
	}
	return *o.PoolCapacity
}

func (o *PgPoolInstanceView) GetPoolCapacityOk() (*int32, bool) {
	if o == nil || IsNil(o.PoolCapacity) {
		return nil, false
	}
	return o.PoolCapacity, true
}

func (o *PgPoolInstanceView) HasPoolCapacity() bool {
	if o != nil && !IsNil(o.PoolCapacity) {
		return true
	}

	return false
}

func (o *PgPoolInstanceView) SetPoolCapacity(v int32) {
	o.PoolCapacity = &v
}

func (o *PgPoolInstanceView) GetStateCounts() map[string]int64 {
	if o == nil || IsNil(o.StateCounts) {
		var ret map[string]int64
		return ret
	}
	return o.StateCounts
}

func (o *PgPoolInstanceView) GetStateCountsOk() (map[string]int64, bool) {
	if o == nil || IsNil(o.StateCounts) {
		return map[string]int64{}, false
	}
	return o.StateCounts, true
}

func (o *PgPoolInstanceView) HasStateCounts() bool {
	if o != nil && !IsNil(o.StateCounts) {
		return true
	}

	return false
}

func (o *PgPoolInstanceView) SetStateCounts(v map[string]int64) {
	o.StateCounts = v
}

func (o PgPoolInstanceView) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o PgPoolInstanceView) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Capacity) {
		toSerialize["capacity"] = o.Capacity
	}
	if !IsNil(o.InstanceName) {
		toSerialize["instanceName"] = o.InstanceName
	}
	if !IsNil(o.LastError) {
		toSerialize["lastError"] = o.LastError
	}
	if !IsNil(o.OldestWaitSeconds) {
		toSerialize["oldestWaitSeconds"] = o.OldestWaitSeconds
	}
	if !IsNil(o.PoolCapacity) {
		toSerialize["poolCapacity"] = o.PoolCapacity
	}
	if !IsNil(o.StateCounts) {
		toSerialize["stateCounts"] = o.StateCounts
	}
	return toSerialize, nil
}

type NullablePgPoolInstanceView struct {
	value *PgPoolInstanceView
	isSet bool
}

func (v NullablePgPoolInstanceView) Get() *PgPoolInstanceView {
	return v.value
}

func (v *NullablePgPoolInstanceView) Set(val *PgPoolInstanceView) {
	v.value = val
	v.isSet = true
}

func (v NullablePgPoolInstanceView) IsSet() bool {
	return v.isSet
}

func (v *NullablePgPoolInstanceView) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullablePgPoolInstanceView(val *PgPoolInstanceView) *NullablePgPoolInstanceView {
	return &NullablePgPoolInstanceView{value: val, isSet: true}
}

func (v NullablePgPoolInstanceView) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullablePgPoolInstanceView) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
