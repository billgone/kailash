package kailashclient

import (
	"bytes"
	"encoding/json"
	"fmt"
	"time"
)

var _ MappedNullable = &Slot{}

type Slot struct {
	Category     *string             `json:"category,omitempty"`
	Connection   *ResourceConnection `json:"connection,omitempty"`
	Credentials  *SlotCredentials    `json:"credentials,omitempty"`
	ExpiresAt    time.Time           `json:"expiresAt"`
	Instance     *InstanceDescriptor `json:"instance,omitempty"`
	Provider     *bool               `json:"provider,omitempty"`
	ResourceName string              `json:"resourceName"`
	Site         *string             `json:"site,omitempty"`
	SlotId       string              `json:"slotId"`
	Status       *string             `json:"status,omitempty"`
	TenantId     *string             `json:"tenantId,omitempty"`
	Urls         map[string]string   `json:"urls,omitempty"`
}

type _Slot Slot

func NewSlot(expiresAt time.Time, resourceName string, slotId string) *Slot {
	this := Slot{}
	this.ExpiresAt = expiresAt
	this.ResourceName = resourceName
	this.SlotId = slotId
	return &this
}

func NewSlotWithDefaults() *Slot {
	this := Slot{}
	return &this
}

func (o *Slot) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *Slot) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *Slot) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *Slot) SetCategory(v string) {
	o.Category = &v
}

func (o *Slot) GetConnection() ResourceConnection {
	if o == nil || IsNil(o.Connection) {
		var ret ResourceConnection
		return ret
	}
	return *o.Connection
}

func (o *Slot) GetConnectionOk() (*ResourceConnection, bool) {
	if o == nil || IsNil(o.Connection) {
		return nil, false
	}
	return o.Connection, true
}

func (o *Slot) HasConnection() bool {
	if o != nil && !IsNil(o.Connection) {
		return true
	}

	return false
}

func (o *Slot) SetConnection(v ResourceConnection) {
	o.Connection = &v
}

func (o *Slot) GetCredentials() SlotCredentials {
	if o == nil || IsNil(o.Credentials) {
		var ret SlotCredentials
		return ret
	}
	return *o.Credentials
}

func (o *Slot) GetCredentialsOk() (*SlotCredentials, bool) {
	if o == nil || IsNil(o.Credentials) {
		return nil, false
	}
	return o.Credentials, true
}

func (o *Slot) HasCredentials() bool {
	if o != nil && !IsNil(o.Credentials) {
		return true
	}

	return false
}

func (o *Slot) SetCredentials(v SlotCredentials) {
	o.Credentials = &v
}

func (o *Slot) GetExpiresAt() time.Time {
	if o == nil {
		var ret time.Time
		return ret
	}

	return o.ExpiresAt
}

func (o *Slot) GetExpiresAtOk() (*time.Time, bool) {
	if o == nil {
		return nil, false
	}
	return &o.ExpiresAt, true
}

func (o *Slot) SetExpiresAt(v time.Time) {
	o.ExpiresAt = v
}

func (o *Slot) GetInstance() InstanceDescriptor {
	if o == nil || IsNil(o.Instance) {
		var ret InstanceDescriptor
		return ret
	}
	return *o.Instance
}

func (o *Slot) GetInstanceOk() (*InstanceDescriptor, bool) {
	if o == nil || IsNil(o.Instance) {
		return nil, false
	}
	return o.Instance, true
}

func (o *Slot) HasInstance() bool {
	if o != nil && !IsNil(o.Instance) {
		return true
	}

	return false
}

func (o *Slot) SetInstance(v InstanceDescriptor) {
	o.Instance = &v
}

func (o *Slot) GetProvider() bool {
	if o == nil || IsNil(o.Provider) {
		var ret bool
		return ret
	}
	return *o.Provider
}

func (o *Slot) GetProviderOk() (*bool, bool) {
	if o == nil || IsNil(o.Provider) {
		return nil, false
	}
	return o.Provider, true
}

func (o *Slot) HasProvider() bool {
	if o != nil && !IsNil(o.Provider) {
		return true
	}

	return false
}

func (o *Slot) SetProvider(v bool) {
	o.Provider = &v
}

func (o *Slot) GetResourceName() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.ResourceName
}

func (o *Slot) GetResourceNameOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.ResourceName, true
}

func (o *Slot) SetResourceName(v string) {
	o.ResourceName = v
}

func (o *Slot) GetSite() string {
	if o == nil || IsNil(o.Site) {
		var ret string
		return ret
	}
	return *o.Site
}

func (o *Slot) GetSiteOk() (*string, bool) {
	if o == nil || IsNil(o.Site) {
		return nil, false
	}
	return o.Site, true
}

func (o *Slot) HasSite() bool {
	if o != nil && !IsNil(o.Site) {
		return true
	}

	return false
}

func (o *Slot) SetSite(v string) {
	o.Site = &v
}

func (o *Slot) GetSlotId() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.SlotId
}

func (o *Slot) GetSlotIdOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.SlotId, true
}

func (o *Slot) SetSlotId(v string) {
	o.SlotId = v
}

func (o *Slot) GetStatus() string {
	if o == nil || IsNil(o.Status) {
		var ret string
		return ret
	}
	return *o.Status
}

func (o *Slot) GetStatusOk() (*string, bool) {
	if o == nil || IsNil(o.Status) {
		return nil, false
	}
	return o.Status, true
}

func (o *Slot) HasStatus() bool {
	if o != nil && !IsNil(o.Status) {
		return true
	}

	return false
}

func (o *Slot) SetStatus(v string) {
	o.Status = &v
}

func (o *Slot) GetTenantId() string {
	if o == nil || IsNil(o.TenantId) {
		var ret string
		return ret
	}
	return *o.TenantId
}

func (o *Slot) GetTenantIdOk() (*string, bool) {
	if o == nil || IsNil(o.TenantId) {
		return nil, false
	}
	return o.TenantId, true
}

func (o *Slot) HasTenantId() bool {
	if o != nil && !IsNil(o.TenantId) {
		return true
	}

	return false
}

func (o *Slot) SetTenantId(v string) {
	o.TenantId = &v
}

func (o *Slot) GetUrls() map[string]string {
	if o == nil || IsNil(o.Urls) {
		var ret map[string]string
		return ret
	}
	return o.Urls
}

func (o *Slot) GetUrlsOk() (map[string]string, bool) {
	if o == nil || IsNil(o.Urls) {
		return map[string]string{}, false
	}
	return o.Urls, true
}

func (o *Slot) HasUrls() bool {
	if o != nil && !IsNil(o.Urls) {
		return true
	}

	return false
}

func (o *Slot) SetUrls(v map[string]string) {
	o.Urls = v
}

func (o Slot) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o Slot) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.Connection) {
		toSerialize["connection"] = o.Connection
	}
	if !IsNil(o.Credentials) {
		toSerialize["credentials"] = o.Credentials
	}
	toSerialize["expiresAt"] = o.ExpiresAt
	if !IsNil(o.Instance) {
		toSerialize["instance"] = o.Instance
	}
	if !IsNil(o.Provider) {
		toSerialize["provider"] = o.Provider
	}
	toSerialize["resourceName"] = o.ResourceName
	if !IsNil(o.Site) {
		toSerialize["site"] = o.Site
	}
	toSerialize["slotId"] = o.SlotId
	if !IsNil(o.Status) {
		toSerialize["status"] = o.Status
	}
	if !IsNil(o.TenantId) {
		toSerialize["tenantId"] = o.TenantId
	}
	if !IsNil(o.Urls) {
		toSerialize["urls"] = o.Urls
	}
	return toSerialize, nil
}

func (o *Slot) UnmarshalJSON(data []byte) (err error) {
	requiredProperties := []string{
		"expiresAt",
		"resourceName",
		"slotId",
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

	varSlot := _Slot{}

	decoder := json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	err = decoder.Decode(&varSlot)

	if err != nil {
		return err
	}

	*o = Slot(varSlot)

	return err
}

type NullableSlot struct {
	value *Slot
	isSet bool
}

func (v NullableSlot) Get() *Slot {
	return v.value
}

func (v *NullableSlot) Set(val *Slot) {
	v.value = val
	v.isSet = true
}

func (v NullableSlot) IsSet() bool {
	return v.isSet
}

func (v *NullableSlot) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableSlot(val *Slot) *NullableSlot {
	return &NullableSlot{value: val, isSet: true}
}

func (v NullableSlot) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableSlot) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
