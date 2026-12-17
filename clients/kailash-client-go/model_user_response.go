package kailashclient

import (
	"encoding/json"
	"time"
)

var _ MappedNullable = &UserResponse{}

type UserResponse struct {
	AgentPool *string    `json:"agentPool,omitempty"`
	CreatedAt *time.Time `json:"createdAt,omitempty"`
	Id        *string    `json:"id,omitempty"`
	NickName  *string    `json:"nickName,omitempty"`
	Role      *string    `json:"role,omitempty"`
	TenantId  *string    `json:"tenantId,omitempty"`
	Username  *string    `json:"username,omitempty"`
}

func NewUserResponse() *UserResponse {
	this := UserResponse{}
	return &this
}

func NewUserResponseWithDefaults() *UserResponse {
	this := UserResponse{}
	return &this
}

func (o *UserResponse) GetAgentPool() string {
	if o == nil || IsNil(o.AgentPool) {
		var ret string
		return ret
	}
	return *o.AgentPool
}

func (o *UserResponse) GetAgentPoolOk() (*string, bool) {
	if o == nil || IsNil(o.AgentPool) {
		return nil, false
	}
	return o.AgentPool, true
}

func (o *UserResponse) HasAgentPool() bool {
	if o != nil && !IsNil(o.AgentPool) {
		return true
	}

	return false
}

func (o *UserResponse) SetAgentPool(v string) {
	o.AgentPool = &v
}

func (o *UserResponse) GetCreatedAt() time.Time {
	if o == nil || IsNil(o.CreatedAt) {
		var ret time.Time
		return ret
	}
	return *o.CreatedAt
}

func (o *UserResponse) GetCreatedAtOk() (*time.Time, bool) {
	if o == nil || IsNil(o.CreatedAt) {
		return nil, false
	}
	return o.CreatedAt, true
}

func (o *UserResponse) HasCreatedAt() bool {
	if o != nil && !IsNil(o.CreatedAt) {
		return true
	}

	return false
}

func (o *UserResponse) SetCreatedAt(v time.Time) {
	o.CreatedAt = &v
}

func (o *UserResponse) GetId() string {
	if o == nil || IsNil(o.Id) {
		var ret string
		return ret
	}
	return *o.Id
}

func (o *UserResponse) GetIdOk() (*string, bool) {
	if o == nil || IsNil(o.Id) {
		return nil, false
	}
	return o.Id, true
}

func (o *UserResponse) HasId() bool {
	if o != nil && !IsNil(o.Id) {
		return true
	}

	return false
}

func (o *UserResponse) SetId(v string) {
	o.Id = &v
}

func (o *UserResponse) GetNickName() string {
	if o == nil || IsNil(o.NickName) {
		var ret string
		return ret
	}
	return *o.NickName
}

func (o *UserResponse) GetNickNameOk() (*string, bool) {
	if o == nil || IsNil(o.NickName) {
		return nil, false
	}
	return o.NickName, true
}

func (o *UserResponse) HasNickName() bool {
	if o != nil && !IsNil(o.NickName) {
		return true
	}

	return false
}

func (o *UserResponse) SetNickName(v string) {
	o.NickName = &v
}

func (o *UserResponse) GetRole() string {
	if o == nil || IsNil(o.Role) {
		var ret string
		return ret
	}
	return *o.Role
}

func (o *UserResponse) GetRoleOk() (*string, bool) {
	if o == nil || IsNil(o.Role) {
		return nil, false
	}
	return o.Role, true
}

func (o *UserResponse) HasRole() bool {
	if o != nil && !IsNil(o.Role) {
		return true
	}

	return false
}

func (o *UserResponse) SetRole(v string) {
	o.Role = &v
}

func (o *UserResponse) GetTenantId() string {
	if o == nil || IsNil(o.TenantId) {
		var ret string
		return ret
	}
	return *o.TenantId
}

func (o *UserResponse) GetTenantIdOk() (*string, bool) {
	if o == nil || IsNil(o.TenantId) {
		return nil, false
	}
	return o.TenantId, true
}

func (o *UserResponse) HasTenantId() bool {
	if o != nil && !IsNil(o.TenantId) {
		return true
	}

	return false
}

func (o *UserResponse) SetTenantId(v string) {
	o.TenantId = &v
}

func (o *UserResponse) GetUsername() string {
	if o == nil || IsNil(o.Username) {
		var ret string
		return ret
	}
	return *o.Username
}

func (o *UserResponse) GetUsernameOk() (*string, bool) {
	if o == nil || IsNil(o.Username) {
		return nil, false
	}
	return o.Username, true
}

func (o *UserResponse) HasUsername() bool {
	if o != nil && !IsNil(o.Username) {
		return true
	}

	return false
}

func (o *UserResponse) SetUsername(v string) {
	o.Username = &v
}

func (o UserResponse) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o UserResponse) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.AgentPool) {
		toSerialize["agentPool"] = o.AgentPool
	}
	if !IsNil(o.CreatedAt) {
		toSerialize["createdAt"] = o.CreatedAt
	}
	if !IsNil(o.Id) {
		toSerialize["id"] = o.Id
	}
	if !IsNil(o.NickName) {
		toSerialize["nickName"] = o.NickName
	}
	if !IsNil(o.Role) {
		toSerialize["role"] = o.Role
	}
	if !IsNil(o.TenantId) {
		toSerialize["tenantId"] = o.TenantId
	}
	if !IsNil(o.Username) {
		toSerialize["username"] = o.Username
	}
	return toSerialize, nil
}

type NullableUserResponse struct {
	value *UserResponse
	isSet bool
}

func (v NullableUserResponse) Get() *UserResponse {
	return v.value
}

func (v *NullableUserResponse) Set(val *UserResponse) {
	v.value = val
	v.isSet = true
}

func (v NullableUserResponse) IsSet() bool {
	return v.isSet
}

func (v *NullableUserResponse) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableUserResponse(val *UserResponse) *NullableUserResponse {
	return &NullableUserResponse{value: val, isSet: true}
}

func (v NullableUserResponse) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableUserResponse) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
