package kailashclient

import (
	"bytes"
	"encoding/json"
	"fmt"
)

var _ MappedNullable = &CreateUserRequest{}

type CreateUserRequest struct {
	AgentPool *string `json:"agentPool,omitempty"`
	NickName  string  `json:"nickName"`
	Password  string  `json:"password"`
	Role      string  `json:"role"`
	TenantId  *string `json:"tenantId,omitempty"`
	Username  string  `json:"username" validate:"regexp=[A-Za-z0-9_.@-]+"`
}

type _CreateUserRequest CreateUserRequest

func NewCreateUserRequest(nickName string, password string, role string, username string) *CreateUserRequest {
	this := CreateUserRequest{}
	this.NickName = nickName
	this.Password = password
	this.Role = role
	this.Username = username
	return &this
}

func NewCreateUserRequestWithDefaults() *CreateUserRequest {
	this := CreateUserRequest{}
	return &this
}

func (o *CreateUserRequest) GetAgentPool() string {
	if o == nil || IsNil(o.AgentPool) {
		var ret string
		return ret
	}
	return *o.AgentPool
}

func (o *CreateUserRequest) GetAgentPoolOk() (*string, bool) {
	if o == nil || IsNil(o.AgentPool) {
		return nil, false
	}
	return o.AgentPool, true
}

func (o *CreateUserRequest) HasAgentPool() bool {
	if o != nil && !IsNil(o.AgentPool) {
		return true
	}

	return false
}

func (o *CreateUserRequest) SetAgentPool(v string) {
	o.AgentPool = &v
}

func (o *CreateUserRequest) GetNickName() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.NickName
}

func (o *CreateUserRequest) GetNickNameOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.NickName, true
}

func (o *CreateUserRequest) SetNickName(v string) {
	o.NickName = v
}

func (o *CreateUserRequest) GetPassword() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.Password
}

func (o *CreateUserRequest) GetPasswordOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.Password, true
}

func (o *CreateUserRequest) SetPassword(v string) {
	o.Password = v
}

func (o *CreateUserRequest) GetRole() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.Role
}

func (o *CreateUserRequest) GetRoleOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.Role, true
}

func (o *CreateUserRequest) SetRole(v string) {
	o.Role = v
}

func (o *CreateUserRequest) GetTenantId() string {
	if o == nil || IsNil(o.TenantId) {
		var ret string
		return ret
	}
	return *o.TenantId
}

func (o *CreateUserRequest) GetTenantIdOk() (*string, bool) {
	if o == nil || IsNil(o.TenantId) {
		return nil, false
	}
	return o.TenantId, true
}

func (o *CreateUserRequest) HasTenantId() bool {
	if o != nil && !IsNil(o.TenantId) {
		return true
	}

	return false
}

func (o *CreateUserRequest) SetTenantId(v string) {
	o.TenantId = &v
}

func (o *CreateUserRequest) GetUsername() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.Username
}

func (o *CreateUserRequest) GetUsernameOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.Username, true
}

func (o *CreateUserRequest) SetUsername(v string) {
	o.Username = v
}

func (o CreateUserRequest) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o CreateUserRequest) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.AgentPool) {
		toSerialize["agentPool"] = o.AgentPool
	}
	toSerialize["nickName"] = o.NickName
	toSerialize["password"] = o.Password
	toSerialize["role"] = o.Role
	if !IsNil(o.TenantId) {
		toSerialize["tenantId"] = o.TenantId
	}
	toSerialize["username"] = o.Username
	return toSerialize, nil
}

func (o *CreateUserRequest) UnmarshalJSON(data []byte) (err error) {
	requiredProperties := []string{
		"nickName",
		"password",
		"role",
		"username",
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

	varCreateUserRequest := _CreateUserRequest{}

	decoder := json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	err = decoder.Decode(&varCreateUserRequest)

	if err != nil {
		return err
	}

	*o = CreateUserRequest(varCreateUserRequest)

	return err
}

type NullableCreateUserRequest struct {
	value *CreateUserRequest
	isSet bool
}

func (v NullableCreateUserRequest) Get() *CreateUserRequest {
	return v.value
}

func (v *NullableCreateUserRequest) Set(val *CreateUserRequest) {
	v.value = val
	v.isSet = true
}

func (v NullableCreateUserRequest) IsSet() bool {
	return v.isSet
}

func (v *NullableCreateUserRequest) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableCreateUserRequest(val *CreateUserRequest) *NullableCreateUserRequest {
	return &NullableCreateUserRequest{value: val, isSet: true}
}

func (v NullableCreateUserRequest) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableCreateUserRequest) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
