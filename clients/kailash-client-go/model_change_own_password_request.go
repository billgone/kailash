package kailashclient

import (
	"bytes"
	"encoding/json"
	"fmt"
)

var _ MappedNullable = &ChangeOwnPasswordRequest{}

type ChangeOwnPasswordRequest struct {
	NewPassword string `json:"newPassword"`
	OldPassword string `json:"oldPassword"`
}

type _ChangeOwnPasswordRequest ChangeOwnPasswordRequest

func NewChangeOwnPasswordRequest(newPassword string, oldPassword string) *ChangeOwnPasswordRequest {
	this := ChangeOwnPasswordRequest{}
	this.NewPassword = newPassword
	this.OldPassword = oldPassword
	return &this
}

func NewChangeOwnPasswordRequestWithDefaults() *ChangeOwnPasswordRequest {
	this := ChangeOwnPasswordRequest{}
	return &this
}

func (o *ChangeOwnPasswordRequest) GetNewPassword() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.NewPassword
}

func (o *ChangeOwnPasswordRequest) GetNewPasswordOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.NewPassword, true
}

func (o *ChangeOwnPasswordRequest) SetNewPassword(v string) {
	o.NewPassword = v
}

func (o *ChangeOwnPasswordRequest) GetOldPassword() string {
	if o == nil {
		var ret string
		return ret
	}

	return o.OldPassword
}

func (o *ChangeOwnPasswordRequest) GetOldPasswordOk() (*string, bool) {
	if o == nil {
		return nil, false
	}
	return &o.OldPassword, true
}

func (o *ChangeOwnPasswordRequest) SetOldPassword(v string) {
	o.OldPassword = v
}

func (o ChangeOwnPasswordRequest) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o ChangeOwnPasswordRequest) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	toSerialize["newPassword"] = o.NewPassword
	toSerialize["oldPassword"] = o.OldPassword
	return toSerialize, nil
}

func (o *ChangeOwnPasswordRequest) UnmarshalJSON(data []byte) (err error) {
	requiredProperties := []string{
		"newPassword",
		"oldPassword",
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

	varChangeOwnPasswordRequest := _ChangeOwnPasswordRequest{}

	decoder := json.NewDecoder(bytes.NewReader(data))
	decoder.DisallowUnknownFields()
	err = decoder.Decode(&varChangeOwnPasswordRequest)

	if err != nil {
		return err
	}

	*o = ChangeOwnPasswordRequest(varChangeOwnPasswordRequest)

	return err
}

type NullableChangeOwnPasswordRequest struct {
	value *ChangeOwnPasswordRequest
	isSet bool
}

func (v NullableChangeOwnPasswordRequest) Get() *ChangeOwnPasswordRequest {
	return v.value
}

func (v *NullableChangeOwnPasswordRequest) Set(val *ChangeOwnPasswordRequest) {
	v.value = val
	v.isSet = true
}

func (v NullableChangeOwnPasswordRequest) IsSet() bool {
	return v.isSet
}

func (v *NullableChangeOwnPasswordRequest) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableChangeOwnPasswordRequest(val *ChangeOwnPasswordRequest) *NullableChangeOwnPasswordRequest {
	return &NullableChangeOwnPasswordRequest{value: val, isSet: true}
}

func (v NullableChangeOwnPasswordRequest) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableChangeOwnPasswordRequest) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
