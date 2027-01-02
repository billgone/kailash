package kailashclient

import (
	"bytes"
	"encoding/json"
	"fmt"
)

var _ MappedNullable = &RedisNsSlotSpec{}

type RedisNsSlotSpec struct {
	CallerApp string `json:"callerApp"`

	CallerRun string    `json:"callerRun"`
	Category  *string   `json:"category,omitempty"`
	Pool      *PoolSpec `json:"pool,omitempty"`

	PrecreateResource    *bool            `json:"precreateResource,omitempty"`
	RequestedCredentials *SlotCredentials `json:"requestedCredentials,omitempty"`
	Seed                 *RedisNsSeedSpec `json:"seed,omitempty"`

	TimeoutSeconds int32 `json:"timeoutSeconds"`

	Version *string `json:"version,omitempty"`
}

type _RedisNsSlotSpec RedisNsSlotSpec

func NewRedisNsSlotSpec(callerApp string, callerRun string, timeoutSeconds int32) *RedisNsSlotSpec {
	this := RedisNsSlotSpec{}
	this.CallerApp = callerApp
	this.CallerRun = callerRun
	var category string = "redis-ns"
	this.Category = &category
	this.TimeoutSeconds = timeoutSeconds
	return &this
}

func NewRedisNsSlotSpecWithDefaults() *RedisNsSlotSpec {
	this := RedisNsSlotSpec{}
	var category string = "redis-ns"
	this.Category = &category
	return &this
}

func (o *RedisNsSlotSpec) GetCallerApp() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.CallerApp
}

func (o *RedisNsSlotSpec) GetCallerAppOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.CallerApp, true
}

func (o *RedisNsSlotSpec) SetCallerApp(v string) {
	o.CallerApp = v
}

func (o *RedisNsSlotSpec) GetCallerRun() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.CallerRun
}

func (o *RedisNsSlotSpec) GetCallerRunOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.CallerRun, true
}

func (o *RedisNsSlotSpec) SetCallerRun(v string) {
	o.CallerRun = v
}

func (o *RedisNsSlotSpec) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *RedisNsSlotSpec) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *RedisNsSlotSpec) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *RedisNsSlotSpec) SetCategory(v string) {
	o.Category = &v
}

func (o *RedisNsSlotSpec) GetPool() PoolSpec {
	if o == nil || IsNil(o.Pool) {
		var ret PoolSpec
		return ret
	}
	return *o.Pool
}

func (o *RedisNsSlotSpec) GetPoolOk() (*PoolSpec, bool) {
	if o == nil || IsNil(o.Pool) {
		return nil, false
	}
	return o.Pool, true
}

func (o *RedisNsSlotSpec) HasPool() bool {
	if o != nil && !IsNil(o.Pool) {
		return true
	}

	return false
}

func (o *RedisNsSlotSpec) SetPool(v PoolSpec) {
	o.Pool = &v
}

func (o *RedisNsSlotSpec) GetPrecreateResource() bool {
	if o == nil || IsNil(o.PrecreateResource) {
		var ret bool
		return ret
	}
	return *o.PrecreateResource
}

func (o *RedisNsSlotSpec) GetPrecreateResourceOk() (*bool, bool) {
	if o == nil || IsNil(o.PrecreateResource) {
		return nil, false
	}
	return o.PrecreateResource, true
}

func (o *RedisNsSlotSpec) HasPrecreateResource() bool {
	if o != nil && !IsNil(o.PrecreateResource) {
		return true
	}

	return false
}

func (o *RedisNsSlotSpec) SetPrecreateResource(v bool) {
	o.PrecreateResource = &v
}

func (o *RedisNsSlotSpec) GetRequestedCredentials() SlotCredentials {
	if o == nil || IsNil(o.RequestedCredentials) {
		var ret SlotCredentials
		return ret
	}
	return *o.RequestedCredentials
}

func (o *RedisNsSlotSpec) GetRequestedCredentialsOk() (*SlotCredentials, bool) {
	if o == nil || IsNil(o.RequestedCredentials) {
		return nil, false
	}
	return o.RequestedCredentials, true
}

func (o *RedisNsSlotSpec) HasRequestedCredentials() bool {
	if o != nil && !IsNil(o.RequestedCredentials) {
		return true
	}

	return false
}

func (o *RedisNsSlotSpec) SetRequestedCredentials(v SlotCredentials) {
	o.RequestedCredentials = &v
}

func (o *RedisNsSlotSpec) GetSeed() RedisNsSeedSpec {
	if o == nil || IsNil(o.Seed) {
		var ret RedisNsSeedSpec
		return ret
	}
	return *o.Seed
}

func (o *RedisNsSlotSpec) GetSeedOk() (*RedisNsSeedSpec, bool) {
	if o == nil || IsNil(o.Seed) {
		return nil, false
	}
	return o.Seed, true
}

func (o *RedisNsSlotSpec) HasSeed() bool {
	if o != nil && !IsNil(o.Seed) {
		return true
	}

	return false
}

func (o *RedisNsSlotSpec) SetSeed(v RedisNsSeedSpec) {
	o.Seed = &v
}

func (o *RedisNsSlotSpec) GetTimeoutSeconds() int32 {
	if o == nil {
		var ret int32
		return ret
	}

	return o.TimeoutSeconds
}

func (o *RedisNsSlotSpec) GetTimeoutSecondsOk() (*int32, bool) {
	if o == nil {
		return nil, false
	}
	return &o.TimeoutSeconds, true
}

func (o *RedisNsSlotSpec) SetTimeoutSeconds(v int32) {
	o.TimeoutSeconds = v
}

func (o *RedisNsSlotSpec) GetVersion() string {
	if o == nil || IsNil(o.Version) {
		var ret string
		return ret
	}
	return *o.Version
}

func (o *RedisNsSlotSpec) GetVersionOk() (*string, bool) {
	if o == nil || IsNil(o.Version) {
		return nil, false
	}
	return o.Version, true
}

func (o *RedisNsSlotSpec) HasVersion() bool {
	if o != nil && !IsNil(o.Version) {
		return true
	}

	return false
}

func (o *RedisNsSlotSpec) SetVersion(v string) {
	o.Version = &v
}

func (o RedisNsSlotSpec) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o RedisNsSlotSpec) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	toSerialize["callerApp"] = o.CallerApp
	toSerialize["callerRun"] = o.CallerRun
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.Pool) {
		toSerialize["pool"] = o.Pool
	}
	if !IsNil(o.PrecreateResource) {
		toSerialize["precreateResource"] = o.PrecreateResource
	}
	if !IsNil(o.RequestedCredentials) {
		toSerialize["requestedCredentials"] = o.RequestedCredentials
	}
	if !IsNil(o.Seed) {
		toSerialize["seed"] = o.Seed
	}
	toSerialize["timeoutSeconds"] = o.TimeoutSeconds
	if !IsNil(o.Version) {
		toSerialize["version"] = o.Version
	}
	return toSerialize, nil
}

func (o *RedisNsSlotSpec) UnmarshalJSON(data []byte) (err error) {
	requiredProperties := []string{
		"callerApp",
		"callerRun",
		"timeoutSeconds",
	}

	allProperties := make(map[string]interface{})

	err = json.Unmarshal(data, &allProperties)

	if err != nil {
		return err
	}

	for _, requiredProperty := range requiredProperties {
		if _, exists := allProperties[requiredProperty]; !exists {
			return fmt.Errorf("no value given for required property %v", requiredProperty)
		}
	}

	varRedisNsSlotSpec := _RedisNsSlotSpec{}

	decoder := json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	err = decoder.Decode(&varRedisNsSlotSpec)

	if err != nil {
		return err
	}

	*o = RedisNsSlotSpec(varRedisNsSlotSpec)

	return err
}

type NullableRedisNsSlotSpec struct {
	value *RedisNsSlotSpec
	isSet bool
}

func (v NullableRedisNsSlotSpec) Get() *RedisNsSlotSpec {
	return v.value
}

func (v *NullableRedisNsSlotSpec) Set(val *RedisNsSlotSpec) {
	v.value = val
	v.isSet = true
}

func (v NullableRedisNsSlotSpec) IsSet() bool {
	return v.isSet
}

func (v *NullableRedisNsSlotSpec) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableRedisNsSlotSpec(val *RedisNsSlotSpec) *NullableRedisNsSlotSpec {
	return &NullableRedisNsSlotSpec{value: val, isSet: true}
}

func (v NullableRedisNsSlotSpec) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableRedisNsSlotSpec) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
