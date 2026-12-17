package kailashclient

import (
	"encoding/json"
	"time"
)

var _ MappedNullable = &InstanceDescriptor{}

type InstanceDescriptor struct {
	ActiveSlots     *int64           `json:"activeSlots,omitempty"`
	AgentId         *string          `json:"agentId,omitempty"`
	Capacity        *int32           `json:"capacity,omitempty"`
	Category        *string          `json:"category,omitempty"`
	Endpoint        *string          `json:"endpoint,omitempty"`
	Gauges          map[string]int64 `json:"gauges,omitempty"`
	Healthy         *bool            `json:"healthy,omitempty"`
	LastProbeDetail *string          `json:"lastProbeDetail,omitempty"`
	LastProbedAt    *time.Time       `json:"lastProbedAt,omitempty"`
	ManagementUrl   *string          `json:"managementUrl,omitempty"`
	Name            *string          `json:"name,omitempty"`
	Site            *string          `json:"site,omitempty"`
	TenantId        *string          `json:"tenantId,omitempty"`
	Version         *string          `json:"version,omitempty"`
}

func NewInstanceDescriptor() *InstanceDescriptor {
	this := InstanceDescriptor{}
	return &this
}

func NewInstanceDescriptorWithDefaults() *InstanceDescriptor {
	this := InstanceDescriptor{}
	return &this
}

func (o *InstanceDescriptor) GetActiveSlots() int64 {
	if o == nil || IsNil(o.ActiveSlots) {
		var ret int64
		return ret
	}
	return *o.ActiveSlots
}

func (o *InstanceDescriptor) GetActiveSlotsOk() (*int64, bool) {
	if o == nil || IsNil(o.ActiveSlots) {
		return nil, false
	}
	return o.ActiveSlots, true
}

func (o *InstanceDescriptor) HasActiveSlots() bool {
	if o != nil && !IsNil(o.ActiveSlots) {
		return true
	}

	return false
}

func (o *InstanceDescriptor) SetActiveSlots(v int64) {
	o.ActiveSlots = &v
}

func (o *InstanceDescriptor) GetAgentId() string {
	if o == nil || IsNil(o.AgentId) {
		var ret string
		return ret
	}
	return *o.AgentId
}

func (o *InstanceDescriptor) GetAgentIdOk() (*string, bool) {
	if o == nil || IsNil(o.AgentId) {
		return nil, false
	}
	return o.AgentId, true
}

func (o *InstanceDescriptor) HasAgentId() bool {
	if o != nil && !IsNil(o.AgentId) {
		return true
	}

	return false
}

func (o *InstanceDescriptor) SetAgentId(v string) {
	o.AgentId = &v
}

func (o *InstanceDescriptor) GetCapacity() int32 {
	if o == nil || IsNil(o.Capacity) {
		var ret int32
		return ret
	}
	return *o.Capacity
}

func (o *InstanceDescriptor) GetCapacityOk() (*int32, bool) {
	if o == nil || IsNil(o.Capacity) {
		return nil, false
	}
	return o.Capacity, true
}

func (o *InstanceDescriptor) HasCapacity() bool {
	if o != nil && !IsNil(o.Capacity) {
		return true
	}

	return false
}

func (o *InstanceDescriptor) SetCapacity(v int32) {
	o.Capacity = &v
}

func (o *InstanceDescriptor) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *InstanceDescriptor) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *InstanceDescriptor) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *InstanceDescriptor) SetCategory(v string) {
	o.Category = &v
}

func (o *InstanceDescriptor) GetEndpoint() string {
	if o == nil || IsNil(o.Endpoint) {
		var ret string
		return ret
	}
	return *o.Endpoint
}

func (o *InstanceDescriptor) GetEndpointOk() (*string, bool) {
	if o == nil || IsNil(o.Endpoint) {
		return nil, false
	}
	return o.Endpoint, true
}

func (o *InstanceDescriptor) HasEndpoint() bool {
	if o != nil && !IsNil(o.Endpoint) {
		return true
	}

	return false
}

func (o *InstanceDescriptor) SetEndpoint(v string) {
	o.Endpoint = &v
}

func (o *InstanceDescriptor) GetGauges() map[string]int64 {
	if o == nil || IsNil(o.Gauges) {
		var ret map[string]int64
		return ret
	}
	return o.Gauges
}

func (o *InstanceDescriptor) GetGaugesOk() (map[string]int64, bool) {
	if o == nil || IsNil(o.Gauges) {
		return map[string]int64{}, false
	}
	return o.Gauges, true
}

func (o *InstanceDescriptor) HasGauges() bool {
	if o != nil && !IsNil(o.Gauges) {
		return true
	}

	return false
}

func (o *InstanceDescriptor) SetGauges(v map[string]int64) {
	o.Gauges = v
}

func (o *InstanceDescriptor) GetHealthy() bool {
	if o == nil || IsNil(o.Healthy) {
		var ret bool
		return ret
	}
	return *o.Healthy
}

func (o *InstanceDescriptor) GetHealthyOk() (*bool, bool) {
	if o == nil || IsNil(o.Healthy) {
		return nil, false
	}
	return o.Healthy, true
}

func (o *InstanceDescriptor) HasHealthy() bool {
	if o != nil && !IsNil(o.Healthy) {
		return true
	}

	return false
}

func (o *InstanceDescriptor) SetHealthy(v bool) {
	o.Healthy = &v
}

func (o *InstanceDescriptor) GetLastProbeDetail() string {
	if o == nil || IsNil(o.LastProbeDetail) {
		var ret string
		return ret
	}
	return *o.LastProbeDetail
}

func (o *InstanceDescriptor) GetLastProbeDetailOk() (*string, bool) {
	if o == nil || IsNil(o.LastProbeDetail) {
		return nil, false
	}
	return o.LastProbeDetail, true
}

func (o *InstanceDescriptor) HasLastProbeDetail() bool {
	if o != nil && !IsNil(o.LastProbeDetail) {
		return true
	}

	return false
}

func (o *InstanceDescriptor) SetLastProbeDetail(v string) {
	o.LastProbeDetail = &v
}

func (o *InstanceDescriptor) GetLastProbedAt() time.Time {
	if o == nil || IsNil(o.LastProbedAt) {
		var ret time.Time
		return ret
	}
	return *o.LastProbedAt
}

func (o *InstanceDescriptor) GetLastProbedAtOk() (*time.Time, bool) {
	if o == nil || IsNil(o.LastProbedAt) {
		return nil, false
	}
	return o.LastProbedAt, true
}

func (o *InstanceDescriptor) HasLastProbedAt() bool {
	if o != nil && !IsNil(o.LastProbedAt) {
		return true
	}

	return false
}

func (o *InstanceDescriptor) SetLastProbedAt(v time.Time) {
	o.LastProbedAt = &v
}

func (o *InstanceDescriptor) GetManagementUrl() string {
	if o == nil || IsNil(o.ManagementUrl) {
		var ret string
		return ret
	}
	return *o.ManagementUrl
}

func (o *InstanceDescriptor) GetManagementUrlOk() (*string, bool) {
	if o == nil || IsNil(o.ManagementUrl) {
		return nil, false
	}
	return o.ManagementUrl, true
}

func (o *InstanceDescriptor) HasManagementUrl() bool {
	if o != nil && !IsNil(o.ManagementUrl) {
		return true
	}

	return false
}

func (o *InstanceDescriptor) SetManagementUrl(v string) {
	o.ManagementUrl = &v
}

func (o *InstanceDescriptor) GetName() string {
	if o == nil || IsNil(o.Name) {
		var ret string
		return ret
	}
	return *o.Name
}

func (o *InstanceDescriptor) GetNameOk() (*string, bool) {
	if o == nil || IsNil(o.Name) {
		return nil, false
	}
	return o.Name, true
}

func (o *InstanceDescriptor) HasName() bool {
	if o != nil && !IsNil(o.Name) {
		return true
	}

	return false
}

func (o *InstanceDescriptor) SetName(v string) {
	o.Name = &v
}

func (o *InstanceDescriptor) GetSite() string {
	if o == nil || IsNil(o.Site) {
		var ret string
		return ret
	}
	return *o.Site
}

func (o *InstanceDescriptor) GetSiteOk() (*string, bool) {
	if o == nil || IsNil(o.Site) {
		return nil, false
	}
	return o.Site, true
}

func (o *InstanceDescriptor) HasSite() bool {
	if o != nil && !IsNil(o.Site) {
		return true
	}

	return false
}

func (o *InstanceDescriptor) SetSite(v string) {
	o.Site = &v
}

func (o *InstanceDescriptor) GetTenantId() string {
	if o == nil || IsNil(o.TenantId) {
		var ret string
		return ret
	}
	return *o.TenantId
}

func (o *InstanceDescriptor) GetTenantIdOk() (*string, bool) {
	if o == nil || IsNil(o.TenantId) {
		return nil, false
	}
	return o.TenantId, true
}

func (o *InstanceDescriptor) HasTenantId() bool {
	if o != nil && !IsNil(o.TenantId) {
		return true
	}

	return false
}

func (o *InstanceDescriptor) SetTenantId(v string) {
	o.TenantId = &v
}

func (o *InstanceDescriptor) GetVersion() string {
	if o == nil || IsNil(o.Version) {
		var ret string
		return ret
	}
	return *o.Version
}

func (o *InstanceDescriptor) GetVersionOk() (*string, bool) {
	if o == nil || IsNil(o.Version) {
		return nil, false
	}
	return o.Version, true
}

func (o *InstanceDescriptor) HasVersion() bool {
	if o != nil && !IsNil(o.Version) {
		return true
	}

	return false
}

func (o *InstanceDescriptor) SetVersion(v string) {
	o.Version = &v
}

func (o InstanceDescriptor) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o InstanceDescriptor) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.ActiveSlots) {
		toSerialize["activeSlots"] = o.ActiveSlots
	}
	if !IsNil(o.AgentId) {
		toSerialize["agentId"] = o.AgentId
	}
	if !IsNil(o.Capacity) {
		toSerialize["capacity"] = o.Capacity
	}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.Endpoint) {
		toSerialize["endpoint"] = o.Endpoint
	}
	if !IsNil(o.Gauges) {
		toSerialize["gauges"] = o.Gauges
	}
	if !IsNil(o.Healthy) {
		toSerialize["healthy"] = o.Healthy
	}
	if !IsNil(o.LastProbeDetail) {
		toSerialize["lastProbeDetail"] = o.LastProbeDetail
	}
	if !IsNil(o.LastProbedAt) {
		toSerialize["lastProbedAt"] = o.LastProbedAt
	}
	if !IsNil(o.ManagementUrl) {
		toSerialize["managementUrl"] = o.ManagementUrl
	}
	if !IsNil(o.Name) {
		toSerialize["name"] = o.Name
	}
	if !IsNil(o.Site) {
		toSerialize["site"] = o.Site
	}
	if !IsNil(o.TenantId) {
		toSerialize["tenantId"] = o.TenantId
	}
	if !IsNil(o.Version) {
		toSerialize["version"] = o.Version
	}
	return toSerialize, nil
}

type NullableInstanceDescriptor struct {
	value *InstanceDescriptor
	isSet bool
}

func (v NullableInstanceDescriptor) Get() *InstanceDescriptor {
	return v.value
}

func (v *NullableInstanceDescriptor) Set(val *InstanceDescriptor) {
	v.value = val
	v.isSet = true
}

func (v NullableInstanceDescriptor) IsSet() bool {
	return v.isSet
}

func (v *NullableInstanceDescriptor) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableInstanceDescriptor(val *InstanceDescriptor) *NullableInstanceDescriptor {
	return &NullableInstanceDescriptor{value: val, isSet: true}
}

func (v NullableInstanceDescriptor) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableInstanceDescriptor) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
