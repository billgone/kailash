package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &CategoryInfo{}

type CategoryInfo struct {
	Category          *string  `json:"category,omitempty"`
	Enabled           *bool    `json:"enabled,omitempty"`
	HealthyCount      *int32   `json:"healthyCount,omitempty"`
	InstanceCount     *int32   `json:"instanceCount,omitempty"`
	SdkVersion        *string  `json:"sdkVersion,omitempty"`
	SpecType          *string  `json:"specType,omitempty"`
	SupportedVersions []string `json:"supportedVersions,omitempty"`
	TotalCapacity     *int32   `json:"totalCapacity,omitempty"`
	TotalUsed         *int64   `json:"totalUsed,omitempty"`
}

func NewCategoryInfo() *CategoryInfo {
	this := CategoryInfo{}
	return &this
}

func NewCategoryInfoWithDefaults() *CategoryInfo {
	this := CategoryInfo{}
	return &this
}

func (o *CategoryInfo) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *CategoryInfo) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *CategoryInfo) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *CategoryInfo) SetCategory(v string) {
	o.Category = &v
}

func (o *CategoryInfo) GetEnabled() bool {
	if o == nil || IsNil(o.Enabled) {
		var ret bool
		return ret
	}
	return *o.Enabled
}

func (o *CategoryInfo) GetEnabledOk() (*bool, bool) {
	if o == nil || IsNil(o.Enabled) {
		return nil, false
	}
	return o.Enabled, true
}

func (o *CategoryInfo) HasEnabled() bool {
	if o != nil && !IsNil(o.Enabled) {
		return true
	}

	return false
}

func (o *CategoryInfo) SetEnabled(v bool) {
	o.Enabled = &v
}

func (o *CategoryInfo) GetHealthyCount() int32 {
	if o == nil || IsNil(o.HealthyCount) {
		var ret int32
		return ret
	}
	return *o.HealthyCount
}

func (o *CategoryInfo) GetHealthyCountOk() (*int32, bool) {
	if o == nil || IsNil(o.HealthyCount) {
		return nil, false
	}
	return o.HealthyCount, true
}

func (o *CategoryInfo) HasHealthyCount() bool {
	if o != nil && !IsNil(o.HealthyCount) {
		return true
	}

	return false
}

func (o *CategoryInfo) SetHealthyCount(v int32) {
	o.HealthyCount = &v
}

func (o *CategoryInfo) GetInstanceCount() int32 {
	if o == nil || IsNil(o.InstanceCount) {
		var ret int32
		return ret
	}
	return *o.InstanceCount
}

func (o *CategoryInfo) GetInstanceCountOk() (*int32, bool) {
	if o == nil || IsNil(o.InstanceCount) {
		return nil, false
	}
	return o.InstanceCount, true
}

func (o *CategoryInfo) HasInstanceCount() bool {
	if o != nil && !IsNil(o.InstanceCount) {
		return true
	}

	return false
}

func (o *CategoryInfo) SetInstanceCount(v int32) {
	o.InstanceCount = &v
}

func (o *CategoryInfo) GetSdkVersion() string {
	if o == nil || IsNil(o.SdkVersion) {
		var ret string
		return ret
	}
	return *o.SdkVersion
}

func (o *CategoryInfo) GetSdkVersionOk() (*string, bool) {
	if o == nil || IsNil(o.SdkVersion) {
		return nil, false
	}
	return o.SdkVersion, true
}

func (o *CategoryInfo) HasSdkVersion() bool {
	if o != nil && !IsNil(o.SdkVersion) {
		return true
	}

	return false
}

func (o *CategoryInfo) SetSdkVersion(v string) {
	o.SdkVersion = &v
}

func (o *CategoryInfo) GetSpecType() string {
	if o == nil || IsNil(o.SpecType) {
		var ret string
		return ret
	}
	return *o.SpecType
}

func (o *CategoryInfo) GetSpecTypeOk() (*string, bool) {
	if o == nil || IsNil(o.SpecType) {
		return nil, false
	}
	return o.SpecType, true
}

func (o *CategoryInfo) HasSpecType() bool {
	if o != nil && !IsNil(o.SpecType) {
		return true
	}

	return false
}

func (o *CategoryInfo) SetSpecType(v string) {
	o.SpecType = &v
}

func (o *CategoryInfo) GetSupportedVersions() []string {
	if o == nil || IsNil(o.SupportedVersions) {
		var ret []string
		return ret
	}
	return o.SupportedVersions
}

func (o *CategoryInfo) GetSupportedVersionsOk() ([]string, bool) {
	if o == nil || IsNil(o.SupportedVersions) {
		return nil, false
	}
	return o.SupportedVersions, true
}

func (o *CategoryInfo) HasSupportedVersions() bool {
	if o != nil && !IsNil(o.SupportedVersions) {
		return true
	}

	return false
}

func (o *CategoryInfo) SetSupportedVersions(v []string) {
	o.SupportedVersions = v
}

func (o *CategoryInfo) GetTotalCapacity() int32 {
	if o == nil || IsNil(o.TotalCapacity) {
		var ret int32
		return ret
	}
	return *o.TotalCapacity
}

func (o *CategoryInfo) GetTotalCapacityOk() (*int32, bool) {
	if o == nil || IsNil(o.TotalCapacity) {
		return nil, false
	}
	return o.TotalCapacity, true
}

func (o *CategoryInfo) HasTotalCapacity() bool {
	if o != nil && !IsNil(o.TotalCapacity) {
		return true
	}

	return false
}

func (o *CategoryInfo) SetTotalCapacity(v int32) {
	o.TotalCapacity = &v
}

func (o *CategoryInfo) GetTotalUsed() int64 {
	if o == nil || IsNil(o.TotalUsed) {
		var ret int64
		return ret
	}
	return *o.TotalUsed
}

func (o *CategoryInfo) GetTotalUsedOk() (*int64, bool) {
	if o == nil || IsNil(o.TotalUsed) {
		return nil, false
	}
	return o.TotalUsed, true
}

func (o *CategoryInfo) HasTotalUsed() bool {
	if o != nil && !IsNil(o.TotalUsed) {
		return true
	}

	return false
}

func (o *CategoryInfo) SetTotalUsed(v int64) {
	o.TotalUsed = &v
}

func (o CategoryInfo) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o CategoryInfo) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.Enabled) {
		toSerialize["enabled"] = o.Enabled
	}
	if !IsNil(o.HealthyCount) {
		toSerialize["healthyCount"] = o.HealthyCount
	}
	if !IsNil(o.InstanceCount) {
		toSerialize["instanceCount"] = o.InstanceCount
	}
	if !IsNil(o.SdkVersion) {
		toSerialize["sdkVersion"] = o.SdkVersion
	}
	if !IsNil(o.SpecType) {
		toSerialize["specType"] = o.SpecType
	}
	if !IsNil(o.SupportedVersions) {
		toSerialize["supportedVersions"] = o.SupportedVersions
	}
	if !IsNil(o.TotalCapacity) {
		toSerialize["totalCapacity"] = o.TotalCapacity
	}
	if !IsNil(o.TotalUsed) {
		toSerialize["totalUsed"] = o.TotalUsed
	}
	return toSerialize, nil
}

type NullableCategoryInfo struct {
	value *CategoryInfo
	isSet bool
}

func (v NullableCategoryInfo) Get() *CategoryInfo {
	return v.value
}

func (v *NullableCategoryInfo) Set(val *CategoryInfo) {
	v.value = val
	v.isSet = true
}

func (v NullableCategoryInfo) IsSet() bool {
	return v.isSet
}

func (v *NullableCategoryInfo) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableCategoryInfo(val *CategoryInfo) *NullableCategoryInfo {
	return &NullableCategoryInfo{value: val, isSet: true}
}

func (v NullableCategoryInfo) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableCategoryInfo) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
