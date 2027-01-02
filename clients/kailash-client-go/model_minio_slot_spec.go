package kailashclient

import (
	"bytes"
	"encoding/json"
	"fmt"
)

var _ MappedNullable = &MinioSlotSpec{}

type MinioSlotSpec struct {
	Bucket *string `json:"bucket,omitempty"`

	CallerApp string `json:"callerApp"`

	CallerRun string    `json:"callerRun"`
	Category  *string   `json:"category,omitempty"`
	Pool      *PoolSpec `json:"pool,omitempty"`

	PrecreateResource    *bool            `json:"precreateResource,omitempty"`
	RequestedCredentials *SlotCredentials `json:"requestedCredentials,omitempty"`
	Seed                 *MinioSeedSpec   `json:"seed,omitempty"`

	TimeoutSeconds int32 `json:"timeoutSeconds"`

	Version *string `json:"version,omitempty"`
}

type _MinioSlotSpec MinioSlotSpec

func NewMinioSlotSpec(callerApp string, callerRun string, timeoutSeconds int32) *MinioSlotSpec {
	this := MinioSlotSpec{}
	this.CallerApp = callerApp
	this.CallerRun = callerRun
	var category string = "minio"
	this.Category = &category
	this.TimeoutSeconds = timeoutSeconds
	return &this
}

func NewMinioSlotSpecWithDefaults() *MinioSlotSpec {
	this := MinioSlotSpec{}
	var category string = "minio"
	this.Category = &category
	return &this
}

func (o *MinioSlotSpec) GetBucket() string {
	if o == nil || IsNil(o.Bucket) {
		var ret string
		return ret
	}
	return *o.Bucket
}

func (o *MinioSlotSpec) GetBucketOk() (*string, bool) {
	if o == nil || IsNil(o.Bucket) {
		return nil, false
	}
	return o.Bucket, true
}

func (o *MinioSlotSpec) HasBucket() bool {
	if o != nil && !IsNil(o.Bucket) {
		return true
	}

	return false
}

func (o *MinioSlotSpec) SetBucket(v string) {
	o.Bucket = &v
}

func (o *MinioSlotSpec) GetCallerApp() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.CallerApp
}

func (o *MinioSlotSpec) GetCallerAppOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.CallerApp, true
}

func (o *MinioSlotSpec) SetCallerApp(v string) {
	o.CallerApp = v
}

func (o *MinioSlotSpec) GetCallerRun() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.CallerRun
}

func (o *MinioSlotSpec) GetCallerRunOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.CallerRun, true
}

func (o *MinioSlotSpec) SetCallerRun(v string) {
	o.CallerRun = v
}

func (o *MinioSlotSpec) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *MinioSlotSpec) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *MinioSlotSpec) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *MinioSlotSpec) SetCategory(v string) {
	o.Category = &v
}

func (o *MinioSlotSpec) GetPool() PoolSpec {
	if o == nil || IsNil(o.Pool) {
		var ret PoolSpec
		return ret
	}
	return *o.Pool
}

func (o *MinioSlotSpec) GetPoolOk() (*PoolSpec, bool) {
	if o == nil || IsNil(o.Pool) {
		return nil, false
	}
	return o.Pool, true
}

func (o *MinioSlotSpec) HasPool() bool {
	if o != nil && !IsNil(o.Pool) {
		return true
	}

	return false
}

func (o *MinioSlotSpec) SetPool(v PoolSpec) {
	o.Pool = &v
}

func (o *MinioSlotSpec) GetPrecreateResource() bool {
	if o == nil || IsNil(o.PrecreateResource) {
		var ret bool
		return ret
	}
	return *o.PrecreateResource
}

func (o *MinioSlotSpec) GetPrecreateResourceOk() (*bool, bool) {
	if o == nil || IsNil(o.PrecreateResource) {
		return nil, false
	}
	return o.PrecreateResource, true
}

func (o *MinioSlotSpec) HasPrecreateResource() bool {
	if o != nil && !IsNil(o.PrecreateResource) {
		return true
	}

	return false
}

func (o *MinioSlotSpec) SetPrecreateResource(v bool) {
	o.PrecreateResource = &v
}

func (o *MinioSlotSpec) GetRequestedCredentials() SlotCredentials {
	if o == nil || IsNil(o.RequestedCredentials) {
		var ret SlotCredentials
		return ret
	}
	return *o.RequestedCredentials
}

func (o *MinioSlotSpec) GetRequestedCredentialsOk() (*SlotCredentials, bool) {
	if o == nil || IsNil(o.RequestedCredentials) {
		return nil, false
	}
	return o.RequestedCredentials, true
}

func (o *MinioSlotSpec) HasRequestedCredentials() bool {
	if o != nil && !IsNil(o.RequestedCredentials) {
		return true
	}

	return false
}

func (o *MinioSlotSpec) SetRequestedCredentials(v SlotCredentials) {
	o.RequestedCredentials = &v
}

func (o *MinioSlotSpec) GetSeed() MinioSeedSpec {
	if o == nil || IsNil(o.Seed) {
		var ret MinioSeedSpec
		return ret
	}
	return *o.Seed
}

func (o *MinioSlotSpec) GetSeedOk() (*MinioSeedSpec, bool) {
	if o == nil || IsNil(o.Seed) {
		return nil, false
	}
	return o.Seed, true
}

func (o *MinioSlotSpec) HasSeed() bool {
	if o != nil && !IsNil(o.Seed) {
		return true
	}

	return false
}

func (o *MinioSlotSpec) SetSeed(v MinioSeedSpec) {
	o.Seed = &v
}

func (o *MinioSlotSpec) GetTimeoutSeconds() int32 {
	if o == nil {
		var ret int32
		return ret
	}

	return o.TimeoutSeconds
}

func (o *MinioSlotSpec) GetTimeoutSecondsOk() (*int32, bool) {
	if o == nil {
		return nil, false
	}
	return &o.TimeoutSeconds, true
}

func (o *MinioSlotSpec) SetTimeoutSeconds(v int32) {
	o.TimeoutSeconds = v
}

func (o *MinioSlotSpec) GetVersion() string {
	if o == nil || IsNil(o.Version) {
		var ret string
		return ret
	}
	return *o.Version
}

func (o *MinioSlotSpec) GetVersionOk() (*string, bool) {
	if o == nil || IsNil(o.Version) {
		return nil, false
	}
	return o.Version, true
}

func (o *MinioSlotSpec) HasVersion() bool {
	if o != nil && !IsNil(o.Version) {
		return true
	}

	return false
}

func (o *MinioSlotSpec) SetVersion(v string) {
	o.Version = &v
}

func (o MinioSlotSpec) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o MinioSlotSpec) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Bucket) {
		toSerialize["bucket"] = o.Bucket
	}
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

func (o *MinioSlotSpec) UnmarshalJSON(data []byte) (err error) {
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

	varMinioSlotSpec := _MinioSlotSpec{}

	decoder := json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	err = decoder.Decode(&varMinioSlotSpec)

	if err != nil {
		return err
	}

	*o = MinioSlotSpec(varMinioSlotSpec)

	return err
}

type NullableMinioSlotSpec struct {
	value *MinioSlotSpec
	isSet bool
}

func (v NullableMinioSlotSpec) Get() *MinioSlotSpec {
	return v.value
}

func (v *NullableMinioSlotSpec) Set(val *MinioSlotSpec) {
	v.value = val
	v.isSet = true
}

func (v NullableMinioSlotSpec) IsSet() bool {
	return v.isSet
}

func (v *NullableMinioSlotSpec) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableMinioSlotSpec(val *MinioSlotSpec) *NullableMinioSlotSpec {
	return &NullableMinioSlotSpec{value: val, isSet: true}
}

func (v NullableMinioSlotSpec) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableMinioSlotSpec) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
