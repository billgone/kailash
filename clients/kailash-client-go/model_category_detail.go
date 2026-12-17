package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &CategoryDetail{}

type CategoryDetail struct {
	Category          *string         `json:"category,omitempty"`
	Description       *string         `json:"description,omitempty"`
	Enabled           *bool           `json:"enabled,omitempty"`
	GaugeFields       []GaugeFieldDoc `json:"gaugeFields,omitempty"`
	HealthyCount      *int32          `json:"healthyCount,omitempty"`
	InstanceCount     *int32          `json:"instanceCount,omitempty"`
	SdkVersion        *string         `json:"sdkVersion,omitempty"`
	SeedFields        []SpecFieldDoc  `json:"seedFields,omitempty"`
	SpecFields        []SpecFieldDoc  `json:"specFields,omitempty"`
	SpecType          *string         `json:"specType,omitempty"`
	SupportedVersions []string        `json:"supportedVersions,omitempty"`
	TotalCapacity     *int32          `json:"totalCapacity,omitempty"`
	TotalUsed         *int64          `json:"totalUsed,omitempty"`
	Usage             *string         `json:"usage,omitempty"`
}

func NewCategoryDetail() *CategoryDetail {
	this := CategoryDetail{}
	return &this
}

func NewCategoryDetailWithDefaults() *CategoryDetail {
	this := CategoryDetail{}
	return &this
}

func (o *CategoryDetail) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *CategoryDetail) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *CategoryDetail) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *CategoryDetail) SetCategory(v string) {
	o.Category = &v
}

func (o *CategoryDetail) GetDescription() string {
	if o == nil || IsNil(o.Description) {
		var ret string
		return ret
	}
	return *o.Description
}

func (o *CategoryDetail) GetDescriptionOk() (*string, bool) {
	if o == nil || IsNil(o.Description) {
		return nil, false
	}
	return o.Description, true
}

func (o *CategoryDetail) HasDescription() bool {
	if o != nil && !IsNil(o.Description) {
		return true
	}

	return false
}

func (o *CategoryDetail) SetDescription(v string) {
	o.Description = &v
}

func (o *CategoryDetail) GetEnabled() bool {
	if o == nil || IsNil(o.Enabled) {
		var ret bool
		return ret
	}
	return *o.Enabled
}

func (o *CategoryDetail) GetEnabledOk() (*bool, bool) {
	if o == nil || IsNil(o.Enabled) {
		return nil, false
	}
	return o.Enabled, true
}

func (o *CategoryDetail) HasEnabled() bool {
	if o != nil && !IsNil(o.Enabled) {
		return true
	}

	return false
}

func (o *CategoryDetail) SetEnabled(v bool) {
	o.Enabled = &v
}

func (o *CategoryDetail) GetGaugeFields() []GaugeFieldDoc {
	if o == nil || IsNil(o.GaugeFields) {
		var ret []GaugeFieldDoc
		return ret
	}
	return o.GaugeFields
}

func (o *CategoryDetail) GetGaugeFieldsOk() ([]GaugeFieldDoc, bool) {
	if o == nil || IsNil(o.GaugeFields) {
		return nil, false
	}
	return o.GaugeFields, true
}

func (o *CategoryDetail) HasGaugeFields() bool {
	if o != nil && !IsNil(o.GaugeFields) {
		return true
	}

	return false
}

func (o *CategoryDetail) SetGaugeFields(v []GaugeFieldDoc) {
	o.GaugeFields = v
}

func (o *CategoryDetail) GetHealthyCount() int32 {
	if o == nil || IsNil(o.HealthyCount) {
		var ret int32
		return ret
	}
	return *o.HealthyCount
}

func (o *CategoryDetail) GetHealthyCountOk() (*int32, bool) {
	if o == nil || IsNil(o.HealthyCount) {
		return nil, false
	}
	return o.HealthyCount, true
}

func (o *CategoryDetail) HasHealthyCount() bool {
	if o != nil && !IsNil(o.HealthyCount) {
		return true
	}

	return false
}

func (o *CategoryDetail) SetHealthyCount(v int32) {
	o.HealthyCount = &v
}

func (o *CategoryDetail) GetInstanceCount() int32 {
	if o == nil || IsNil(o.InstanceCount) {
		var ret int32
		return ret
	}
	return *o.InstanceCount
}

func (o *CategoryDetail) GetInstanceCountOk() (*int32, bool) {
	if o == nil || IsNil(o.InstanceCount) {
		return nil, false
	}
	return o.InstanceCount, true
}

func (o *CategoryDetail) HasInstanceCount() bool {
	if o != nil && !IsNil(o.InstanceCount) {
		return true
	}

	return false
}

func (o *CategoryDetail) SetInstanceCount(v int32) {
	o.InstanceCount = &v
}

func (o *CategoryDetail) GetSdkVersion() string {
	if o == nil || IsNil(o.SdkVersion) {
		var ret string
		return ret
	}
	return *o.SdkVersion
}

func (o *CategoryDetail) GetSdkVersionOk() (*string, bool) {
	if o == nil || IsNil(o.SdkVersion) {
		return nil, false
	}
	return o.SdkVersion, true
}

func (o *CategoryDetail) HasSdkVersion() bool {
	if o != nil && !IsNil(o.SdkVersion) {
		return true
	}

	return false
}

func (o *CategoryDetail) SetSdkVersion(v string) {
	o.SdkVersion = &v
}

func (o *CategoryDetail) GetSeedFields() []SpecFieldDoc {
	if o == nil || IsNil(o.SeedFields) {
		var ret []SpecFieldDoc
		return ret
	}
	return o.SeedFields
}

func (o *CategoryDetail) GetSeedFieldsOk() ([]SpecFieldDoc, bool) {
	if o == nil || IsNil(o.SeedFields) {
		return nil, false
	}
	return o.SeedFields, true
}

func (o *CategoryDetail) HasSeedFields() bool {
	if o != nil && !IsNil(o.SeedFields) {
		return true
	}

	return false
}

func (o *CategoryDetail) SetSeedFields(v []SpecFieldDoc) {
	o.SeedFields = v
}

func (o *CategoryDetail) GetSpecFields() []SpecFieldDoc {
	if o == nil || IsNil(o.SpecFields) {
		var ret []SpecFieldDoc
		return ret
	}
	return o.SpecFields
}

func (o *CategoryDetail) GetSpecFieldsOk() ([]SpecFieldDoc, bool) {
	if o == nil || IsNil(o.SpecFields) {
		return nil, false
	}
	return o.SpecFields, true
}

func (o *CategoryDetail) HasSpecFields() bool {
	if o != nil && !IsNil(o.SpecFields) {
		return true
	}

	return false
}

func (o *CategoryDetail) SetSpecFields(v []SpecFieldDoc) {
	o.SpecFields = v
}

func (o *CategoryDetail) GetSpecType() string {
	if o == nil || IsNil(o.SpecType) {
		var ret string
		return ret
	}
	return *o.SpecType
}

func (o *CategoryDetail) GetSpecTypeOk() (*string, bool) {
	if o == nil || IsNil(o.SpecType) {
		return nil, false
	}
	return o.SpecType, true
}

func (o *CategoryDetail) HasSpecType() bool {
	if o != nil && !IsNil(o.SpecType) {
		return true
	}

	return false
}

func (o *CategoryDetail) SetSpecType(v string) {
	o.SpecType = &v
}

func (o *CategoryDetail) GetSupportedVersions() []string {
	if o == nil || IsNil(o.SupportedVersions) {
		var ret []string
		return ret
	}
	return o.SupportedVersions
}

func (o *CategoryDetail) GetSupportedVersionsOk() ([]string, bool) {
	if o == nil || IsNil(o.SupportedVersions) {
		return nil, false
	}
	return o.SupportedVersions, true
}

func (o *CategoryDetail) HasSupportedVersions() bool {
	if o != nil && !IsNil(o.SupportedVersions) {
		return true
	}

	return false
}

func (o *CategoryDetail) SetSupportedVersions(v []string) {
	o.SupportedVersions = v
}

func (o *CategoryDetail) GetTotalCapacity() int32 {
	if o == nil || IsNil(o.TotalCapacity) {
		var ret int32
		return ret
	}
	return *o.TotalCapacity
}

func (o *CategoryDetail) GetTotalCapacityOk() (*int32, bool) {
	if o == nil || IsNil(o.TotalCapacity) {
		return nil, false
	}
	return o.TotalCapacity, true
}

func (o *CategoryDetail) HasTotalCapacity() bool {
	if o != nil && !IsNil(o.TotalCapacity) {
		return true
	}

	return false
}

func (o *CategoryDetail) SetTotalCapacity(v int32) {
	o.TotalCapacity = &v
}

func (o *CategoryDetail) GetTotalUsed() int64 {
	if o == nil || IsNil(o.TotalUsed) {
		var ret int64
		return ret
	}
	return *o.TotalUsed
}

func (o *CategoryDetail) GetTotalUsedOk() (*int64, bool) {
	if o == nil || IsNil(o.TotalUsed) {
		return nil, false
	}
	return o.TotalUsed, true
}

func (o *CategoryDetail) HasTotalUsed() bool {
	if o != nil && !IsNil(o.TotalUsed) {
		return true
	}

	return false
}

func (o *CategoryDetail) SetTotalUsed(v int64) {
	o.TotalUsed = &v
}

func (o *CategoryDetail) GetUsage() string {
	if o == nil || IsNil(o.Usage) {
		var ret string
		return ret
	}
	return *o.Usage
}

func (o *CategoryDetail) GetUsageOk() (*string, bool) {
	if o == nil || IsNil(o.Usage) {
		return nil, false
	}
	return o.Usage, true
}

func (o *CategoryDetail) HasUsage() bool {
	if o != nil && !IsNil(o.Usage) {
		return true
	}

	return false
}

func (o *CategoryDetail) SetUsage(v string) {
	o.Usage = &v
}

func (o CategoryDetail) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o CategoryDetail) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.Description) {
		toSerialize["description"] = o.Description
	}
	if !IsNil(o.Enabled) {
		toSerialize["enabled"] = o.Enabled
	}
	if !IsNil(o.GaugeFields) {
		toSerialize["gaugeFields"] = o.GaugeFields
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
	if !IsNil(o.SeedFields) {
		toSerialize["seedFields"] = o.SeedFields
	}
	if !IsNil(o.SpecFields) {
		toSerialize["specFields"] = o.SpecFields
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
	if !IsNil(o.Usage) {
		toSerialize["usage"] = o.Usage
	}
	return toSerialize, nil
}

type NullableCategoryDetail struct {
	value *CategoryDetail
	isSet bool
}

func (v NullableCategoryDetail) Get() *CategoryDetail {
	return v.value
}

func (v *NullableCategoryDetail) Set(val *CategoryDetail) {
	v.value = val
	v.isSet = true
}

func (v NullableCategoryDetail) IsSet() bool {
	return v.isSet
}

func (v *NullableCategoryDetail) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableCategoryDetail(val *CategoryDetail) *NullableCategoryDetail {
	return &NullableCategoryDetail{value: val, isSet: true}
}

func (v NullableCategoryDetail) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableCategoryDetail) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
