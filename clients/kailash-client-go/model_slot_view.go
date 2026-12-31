package kailashclient

import (
	"bytes"
	"encoding/json"
	"fmt"
	"time"
)

var _ MappedNullable = &SlotView{}

type SlotView struct {
	CallerApp     *string             `json:"callerApp,omitempty"`
	CallerRun     *string             `json:"callerRun,omitempty"`
	Category      *string             `json:"category,omitempty"`
	Connection    *ResourceConnection `json:"connection,omitempty"`
	CreatedAt     *time.Time          `json:"createdAt,omitempty"`
	Credentials   *SlotCredentials    `json:"credentials,omitempty"`
	ExpiresAt     time.Time           `json:"expiresAt"`
	OwnerNickName *string             `json:"ownerNickName,omitempty"`
	OwnerUsername *string             `json:"ownerUsername,omitempty"`
	Provider      *bool               `json:"provider,omitempty"`
	ResourceName  string              `json:"resourceName"`
	Site          *string             `json:"site,omitempty"`
	SlotId        string              `json:"slotId"`
	Status        *string             `json:"status,omitempty"`
	TenantId      *string             `json:"tenantId,omitempty"`
	Urls          map[string]string   `json:"urls,omitempty"`
}

type _SlotView SlotView

func NewSlotView(expiresAt time.Time, resourceName string, slotId string) *SlotView {
	this := SlotView{}
	this.ExpiresAt = expiresAt
	this.ResourceName = resourceName
	this.SlotId = slotId
	return &this
}

func NewSlotViewWithDefaults() *SlotView {
	this := SlotView{}
	return &this
}

func (o *SlotView) GetCallerApp() string {
	if o == nil || IsNil(o.CallerApp) {
		var ret string
		return ret
	}
	return *o.CallerApp
}

func (o *SlotView) GetCallerAppOk() (*string, bool) {
	if o == nil || IsNil(o.CallerApp) {
		return nil, false
	}
	return o.CallerApp, true
}

func (o *SlotView) HasCallerApp() bool {
	if o != nil && !IsNil(o.CallerApp) {
		return true
	}

	return false
}

func (o *SlotView) SetCallerApp(v string) {
	o.CallerApp = &v
}

func (o *SlotView) GetCallerRun() string {
	if o == nil || IsNil(o.CallerRun) {
		var ret string
		return ret
	}
	return *o.CallerRun
}

func (o *SlotView) GetCallerRunOk() (*string, bool) {
	if o == nil || IsNil(o.CallerRun) {
		return nil, false
	}
	return o.CallerRun, true
}

func (o *SlotView) HasCallerRun() bool {
	if o != nil && !IsNil(o.CallerRun) {
		return true
	}

	return false
}

func (o *SlotView) SetCallerRun(v string) {
	o.CallerRun = &v
}

func (o *SlotView) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *SlotView) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *SlotView) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *SlotView) SetCategory(v string) {
	o.Category = &v
}

func (o *SlotView) GetConnection() ResourceConnection {
	if o == nil || IsNil(o.Connection) {
		var ret ResourceConnection
		return ret
	}
	return *o.Connection
}

func (o *SlotView) GetConnectionOk() (*ResourceConnection, bool) {
	if o == nil || IsNil(o.Connection) {
		return nil, false
	}
	return o.Connection, true
}

func (o *SlotView) HasConnection() bool {
	if o != nil && !IsNil(o.Connection) {
		return true
	}

	return false
}

func (o *SlotView) SetConnection(v ResourceConnection) {
	o.Connection = &v
}

func (o *SlotView) GetCreatedAt() time.Time {
	if o == nil || IsNil(o.CreatedAt) {
		var ret time.Time
		return ret
	}
	return *o.CreatedAt
}

func (o *SlotView) GetCreatedAtOk() (*time.Time, bool) {
	if o == nil || IsNil(o.CreatedAt) {
		return nil, false
	}
	return o.CreatedAt, true
}

func (o *SlotView) HasCreatedAt() bool {
	if o != nil && !IsNil(o.CreatedAt) {
		return true
	}

	return false
}

func (o *SlotView) SetCreatedAt(v time.Time) {
	o.CreatedAt = &v
}

func (o *SlotView) GetCredentials() SlotCredentials {
	if o == nil || IsNil(o.Credentials) {
		var ret SlotCredentials
		return ret
	}
	return *o.Credentials
}

func (o *SlotView) GetCredentialsOk() (*SlotCredentials, bool) {
	if o == nil || IsNil(o.Credentials) {
		return nil, false
	}
	return o.Credentials, true
}

func (o *SlotView) HasCredentials() bool {
	if o != nil && !IsNil(o.Credentials) {
		return true
	}

	return false
}

func (o *SlotView) SetCredentials(v SlotCredentials) {
	o.Credentials = &v
}

func (o *SlotView) GetExpiresAt() time.Time {
	if o == nil {
		var ret time.Time
		return ret
	}

	return o.ExpiresAt
}

func (o *SlotView) GetExpiresAtOk() (*time.Time, bool) {
	if o == nil {
		return nil, false
	}
	return &o.ExpiresAt, true
}

func (o *SlotView) SetExpiresAt(v time.Time) {
	o.ExpiresAt = v
}

func (o *SlotView) GetOwnerNickName() string {
	if o == nil || IsNil(o.OwnerNickName) {
		var ret string
		return ret
	}
	return *o.OwnerNickName
}

func (o *SlotView) GetOwnerNickNameOk() (*string, bool) {
	if o == nil || IsNil(o.OwnerNickName) {
		return nil, false
	}
	return o.OwnerNickName, true
}

func (o *SlotView) HasOwnerNickName() bool {
	if o != nil && !IsNil(o.OwnerNickName) {
		return true
	}

	return false
}

func (o *SlotView) SetOwnerNickName(v string) {
	o.OwnerNickName = &v
}

func (o *SlotView) GetOwnerUsername() string {
	if o == nil || IsNil(o.OwnerUsername) {
		var ret string
		return ret
	}
	return *o.OwnerUsername
}

func (o *SlotView) GetOwnerUsernameOk() (*string, bool) {
	if o == nil || IsNil(o.OwnerUsername) {
		return nil, false
	}
	return o.OwnerUsername, true
}

func (o *SlotView) HasOwnerUsername() bool {
	if o != nil && !IsNil(o.OwnerUsername) {
		return true
	}

	return false
}

func (o *SlotView) SetOwnerUsername(v string) {
	o.OwnerUsername = &v
}

func (o *SlotView) GetProvider() bool {
	if o == nil || IsNil(o.Provider) {
		var ret bool
		return ret
	}
	return *o.Provider
}

func (o *SlotView) GetProviderOk() (*bool, bool) {
	if o == nil || IsNil(o.Provider) {
		return nil, false
	}
	return o.Provider, true
}

func (o *SlotView) HasProvider() bool {
	if o != nil && !IsNil(o.Provider) {
		return true
	}

	return false
}

func (o *SlotView) SetProvider(v bool) {
	o.Provider = &v
}

func (o *SlotView) GetResourceName() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.ResourceName
}

func (o *SlotView) GetResourceNameOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.ResourceName, true
}

func (o *SlotView) SetResourceName(v string) {
	o.ResourceName = v
}

func (o *SlotView) GetSite() string {
	if o == nil || IsNil(o.Site) {
		var ret string
		return ret
	}
	return *o.Site
}

func (o *SlotView) GetSiteOk() (*string, bool) {
	if o == nil || IsNil(o.Site) {
		return nil, false
	}
	return o.Site, true
}

func (o *SlotView) HasSite() bool {
	if o != nil && !IsNil(o.Site) {
		return true
	}

	return false
}

func (o *SlotView) SetSite(v string) {
	o.Site = &v
}

func (o *SlotView) GetSlotId() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.SlotId
}

func (o *SlotView) GetSlotIdOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.SlotId, true
}

func (o *SlotView) SetSlotId(v string) {
	o.SlotId = v
}

func (o *SlotView) GetStatus() string {
	if o == nil || IsNil(o.Status) {
		var ret string
		return ret
	}
	return *o.Status
}

func (o *SlotView) GetStatusOk() (*string, bool) {
	if o == nil || IsNil(o.Status) {
		return nil, false
	}
	return o.Status, true
}

func (o *SlotView) HasStatus() bool {
	if o != nil && !IsNil(o.Status) {
		return true
	}

	return false
}

func (o *SlotView) SetStatus(v string) {
	o.Status = &v
}

func (o *SlotView) GetTenantId() string {
	if o == nil || IsNil(o.TenantId) {
		var ret string
		return ret
	}
	return *o.TenantId
}

func (o *SlotView) GetTenantIdOk() (*string, bool) {
	if o == nil || IsNil(o.TenantId) {
		return nil, false
	}
	return o.TenantId, true
}

func (o *SlotView) HasTenantId() bool {
	if o != nil && !IsNil(o.TenantId) {
		return true
	}

	return false
}

func (o *SlotView) SetTenantId(v string) {
	o.TenantId = &v
}

func (o *SlotView) GetUrls() map[string]string {
	if o == nil || IsNil(o.Urls) {
		var ret map[string]string
		return ret
	}
	return o.Urls
}

func (o *SlotView) GetUrlsOk() (map[string]string, bool) {
	if o == nil || IsNil(o.Urls) {
		return map[string]string{}, false
	}
	return o.Urls, true
}

func (o *SlotView) HasUrls() bool {
	if o != nil && !IsNil(o.Urls) {
		return true
	}

	return false
}

func (o *SlotView) SetUrls(v map[string]string) {
	o.Urls = v
}

func (o SlotView) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o SlotView) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.CallerApp) {
		toSerialize["callerApp"] = o.CallerApp
	}
	if !IsNil(o.CallerRun) {
		toSerialize["callerRun"] = o.CallerRun
	}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.Connection) {
		toSerialize["connection"] = o.Connection
	}
	if !IsNil(o.CreatedAt) {
		toSerialize["createdAt"] = o.CreatedAt
	}
	if !IsNil(o.Credentials) {
		toSerialize["credentials"] = o.Credentials
	}
	toSerialize["expiresAt"] = o.ExpiresAt
	if !IsNil(o.OwnerNickName) {
		toSerialize["ownerNickName"] = o.OwnerNickName
	}
	if !IsNil(o.OwnerUsername) {
		toSerialize["ownerUsername"] = o.OwnerUsername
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

func (o *SlotView) UnmarshalJSON(data []byte) (err error) {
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

	varSlotView := _SlotView{}

	decoder := json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	err = decoder.Decode(&varSlotView)

	if err != nil {
		return err
	}

	*o = SlotView(varSlotView)

	return err
}

type NullableSlotView struct {
	value *SlotView
	isSet bool
}

func (v NullableSlotView) Get() *SlotView {
	return v.value
}

func (v *NullableSlotView) Set(val *SlotView) {
	v.value = val
	v.isSet = true
}

func (v NullableSlotView) IsSet() bool {
	return v.isSet
}

func (v *NullableSlotView) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableSlotView(val *SlotView) *NullableSlotView {
	return &NullableSlotView{value: val, isSet: true}
}

func (v NullableSlotView) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableSlotView) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
