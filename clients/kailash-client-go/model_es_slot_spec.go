package kailashclient

import (
	"bytes"
	"encoding/json"
	"fmt"
)

var _ MappedNullable = &EsSlotSpec{}

type EsSlotSpec struct {
	CallerApp string `json:"callerApp"`

	CallerRun   string    `json:"callerRun"`
	Category    *string   `json:"category,omitempty"`
	IndexConfig *JsonNode `json:"indexConfig,omitempty"`

	IndexSuffix *string   `json:"indexSuffix,omitempty"`
	Pool        *PoolSpec `json:"pool,omitempty"`

	PrecreateResource    *bool            `json:"precreateResource,omitempty"`
	RequestedCredentials *SlotCredentials `json:"requestedCredentials,omitempty"`
	Seed                 *EsSeedSpec      `json:"seed,omitempty"`

	Templates []EsTemplateDeclaration `json:"templates,omitempty"`

	TimeoutSeconds int32 `json:"timeoutSeconds"`

	Version *string `json:"version,omitempty"`
}

type _EsSlotSpec EsSlotSpec

func NewEsSlotSpec(callerApp string, callerRun string, timeoutSeconds int32) *EsSlotSpec {
	this := EsSlotSpec{}
	this.CallerApp = callerApp
	this.CallerRun = callerRun
	var category string = "elasticsearch"
	this.Category = &category
	this.TimeoutSeconds = timeoutSeconds
	return &this
}

func NewEsSlotSpecWithDefaults() *EsSlotSpec {
	this := EsSlotSpec{}
	var category string = "elasticsearch"
	this.Category = &category
	return &this
}

func (o *EsSlotSpec) GetCallerApp() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.CallerApp
}

func (o *EsSlotSpec) GetCallerAppOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.CallerApp, true
}

func (o *EsSlotSpec) SetCallerApp(v string) {
	o.CallerApp = v
}

func (o *EsSlotSpec) GetCallerRun() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.CallerRun
}

func (o *EsSlotSpec) GetCallerRunOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.CallerRun, true
}

func (o *EsSlotSpec) SetCallerRun(v string) {
	o.CallerRun = v
}

func (o *EsSlotSpec) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *EsSlotSpec) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *EsSlotSpec) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *EsSlotSpec) SetCategory(v string) {
	o.Category = &v
}

func (o *EsSlotSpec) GetIndexConfig() JsonNode {
	if o == nil || IsNil(o.IndexConfig) {
		var ret JsonNode
		return ret
	}
	return *o.IndexConfig
}

func (o *EsSlotSpec) GetIndexConfigOk() (*JsonNode, bool) {
	if o == nil || IsNil(o.IndexConfig) {
		return nil, false
	}
	return o.IndexConfig, true
}

func (o *EsSlotSpec) HasIndexConfig() bool {
	if o != nil && !IsNil(o.IndexConfig) {
		return true
	}

	return false
}

func (o *EsSlotSpec) SetIndexConfig(v JsonNode) {
	o.IndexConfig = &v
}

func (o *EsSlotSpec) GetIndexSuffix() string {
	if o == nil || IsNil(o.IndexSuffix) {
		var ret string
		return ret
	}
	return *o.IndexSuffix
}

func (o *EsSlotSpec) GetIndexSuffixOk() (*string, bool) {
	if o == nil || IsNil(o.IndexSuffix) {
		return nil, false
	}
	return o.IndexSuffix, true
}

func (o *EsSlotSpec) HasIndexSuffix() bool {
	if o != nil && !IsNil(o.IndexSuffix) {
		return true
	}

	return false
}

func (o *EsSlotSpec) SetIndexSuffix(v string) {
	o.IndexSuffix = &v
}

func (o *EsSlotSpec) GetPool() PoolSpec {
	if o == nil || IsNil(o.Pool) {
		var ret PoolSpec
		return ret
	}
	return *o.Pool
}

func (o *EsSlotSpec) GetPoolOk() (*PoolSpec, bool) {
	if o == nil || IsNil(o.Pool) {
		return nil, false
	}
	return o.Pool, true
}

func (o *EsSlotSpec) HasPool() bool {
	if o != nil && !IsNil(o.Pool) {
		return true
	}

	return false
}

func (o *EsSlotSpec) SetPool(v PoolSpec) {
	o.Pool = &v
}

func (o *EsSlotSpec) GetPrecreateResource() bool {
	if o == nil || IsNil(o.PrecreateResource) {
		var ret bool
		return ret
	}
	return *o.PrecreateResource
}

func (o *EsSlotSpec) GetPrecreateResourceOk() (*bool, bool) {
	if o == nil || IsNil(o.PrecreateResource) {
		return nil, false
	}
	return o.PrecreateResource, true
}

func (o *EsSlotSpec) HasPrecreateResource() bool {
	if o != nil && !IsNil(o.PrecreateResource) {
		return true
	}

	return false
}

func (o *EsSlotSpec) SetPrecreateResource(v bool) {
	o.PrecreateResource = &v
}

func (o *EsSlotSpec) GetRequestedCredentials() SlotCredentials {
	if o == nil || IsNil(o.RequestedCredentials) {
		var ret SlotCredentials
		return ret
	}
	return *o.RequestedCredentials
}

func (o *EsSlotSpec) GetRequestedCredentialsOk() (*SlotCredentials, bool) {
	if o == nil || IsNil(o.RequestedCredentials) {
		return nil, false
	}
	return o.RequestedCredentials, true
}

func (o *EsSlotSpec) HasRequestedCredentials() bool {
	if o != nil && !IsNil(o.RequestedCredentials) {
		return true
	}

	return false
}

func (o *EsSlotSpec) SetRequestedCredentials(v SlotCredentials) {
	o.RequestedCredentials = &v
}

func (o *EsSlotSpec) GetSeed() EsSeedSpec {
	if o == nil || IsNil(o.Seed) {
		var ret EsSeedSpec
		return ret
	}
	return *o.Seed
}

func (o *EsSlotSpec) GetSeedOk() (*EsSeedSpec, bool) {
	if o == nil || IsNil(o.Seed) {
		return nil, false
	}
	return o.Seed, true
}

func (o *EsSlotSpec) HasSeed() bool {
	if o != nil && !IsNil(o.Seed) {
		return true
	}

	return false
}

func (o *EsSlotSpec) SetSeed(v EsSeedSpec) {
	o.Seed = &v
}

func (o *EsSlotSpec) GetTemplates() []EsTemplateDeclaration {
	if o == nil || IsNil(o.Templates) {
		var ret []EsTemplateDeclaration
		return ret
	}
	return o.Templates
}

func (o *EsSlotSpec) GetTemplatesOk() ([]EsTemplateDeclaration, bool) {
	if o == nil || IsNil(o.Templates) {
		return nil, false
	}
	return o.Templates, true
}

func (o *EsSlotSpec) HasTemplates() bool {
	if o != nil && !IsNil(o.Templates) {
		return true
	}

	return false
}

func (o *EsSlotSpec) SetTemplates(v []EsTemplateDeclaration) {
	o.Templates = v
}

func (o *EsSlotSpec) GetTimeoutSeconds() int32 {
	if o == nil {
		var ret int32
		return ret
	}

	return o.TimeoutSeconds
}

func (o *EsSlotSpec) GetTimeoutSecondsOk() (*int32, bool) {
	if o == nil {
		return nil, false
	}
	return &o.TimeoutSeconds, true
}

func (o *EsSlotSpec) SetTimeoutSeconds(v int32) {
	o.TimeoutSeconds = v
}

func (o *EsSlotSpec) GetVersion() string {
	if o == nil || IsNil(o.Version) {
		var ret string
		return ret
	}
	return *o.Version
}

func (o *EsSlotSpec) GetVersionOk() (*string, bool) {
	if o == nil || IsNil(o.Version) {
		return nil, false
	}
	return o.Version, true
}

func (o *EsSlotSpec) HasVersion() bool {
	if o != nil && !IsNil(o.Version) {
		return true
	}

	return false
}

func (o *EsSlotSpec) SetVersion(v string) {
	o.Version = &v
}

func (o EsSlotSpec) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o EsSlotSpec) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	toSerialize["callerApp"] = o.CallerApp
	toSerialize["callerRun"] = o.CallerRun
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.IndexConfig) {
		toSerialize["indexConfig"] = o.IndexConfig
	}
	if !IsNil(o.IndexSuffix) {
		toSerialize["indexSuffix"] = o.IndexSuffix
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
	if !IsNil(o.Templates) {
		toSerialize["templates"] = o.Templates
	}
	toSerialize["timeoutSeconds"] = o.TimeoutSeconds
	if !IsNil(o.Version) {
		toSerialize["version"] = o.Version
	}
	return toSerialize, nil
}

func (o *EsSlotSpec) UnmarshalJSON(data []byte) (err error) {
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

	varEsSlotSpec := _EsSlotSpec{}

	decoder := json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	err = decoder.Decode(&varEsSlotSpec)

	if err != nil {
		return err
	}

	*o = EsSlotSpec(varEsSlotSpec)

	return err
}

type NullableEsSlotSpec struct {
	value *EsSlotSpec
	isSet bool
}

func (v NullableEsSlotSpec) Get() *EsSlotSpec {
	return v.value
}

func (v *NullableEsSlotSpec) Set(val *EsSlotSpec) {
	v.value = val
	v.isSet = true
}

func (v NullableEsSlotSpec) IsSet() bool {
	return v.isSet
}

func (v *NullableEsSlotSpec) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableEsSlotSpec(val *EsSlotSpec) *NullableEsSlotSpec {
	return &NullableEsSlotSpec{value: val, isSet: true}
}

func (v NullableEsSlotSpec) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableEsSlotSpec) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
