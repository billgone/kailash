package kailashclient

import (
	"encoding/json"
)

var _ MappedNullable = &JsonNode{}

type JsonNode struct {
	Array               *bool   `json:"array,omitempty"`
	BigDecimal          *bool   `json:"bigDecimal,omitempty"`
	BigInteger          *bool   `json:"bigInteger,omitempty"`
	Binary              *bool   `json:"binary,omitempty"`
	Boolean             *bool   `json:"boolean,omitempty"`
	Container           *bool   `json:"container,omitempty"`
	Double              *bool   `json:"double,omitempty"`
	EmbeddedValue       *bool   `json:"embeddedValue,omitempty"`
	Empty               *bool   `json:"empty,omitempty"`
	Float               *bool   `json:"float,omitempty"`
	FloatingPointNumber *bool   `json:"floatingPointNumber,omitempty"`
	Int                 *bool   `json:"int,omitempty"`
	IntegralNumber      *bool   `json:"integralNumber,omitempty"`
	Long                *bool   `json:"long,omitempty"`
	MissingNode         *bool   `json:"missingNode,omitempty"`
	NodeType            *string `json:"nodeType,omitempty"`
	Null                *bool   `json:"null,omitempty"`
	Number              *bool   `json:"number,omitempty"`
	Object              *bool   `json:"object,omitempty"`
	Pojo                *bool   `json:"pojo,omitempty"`
	Short               *bool   `json:"short,omitempty"`
	String              *bool   `json:"string,omitempty"`

	Textual   *bool `json:"textual,omitempty"`
	ValueNode *bool `json:"valueNode,omitempty"`
}

func NewJsonNode() *JsonNode {
	this := JsonNode{}
	return &this
}

func NewJsonNodeWithDefaults() *JsonNode {
	this := JsonNode{}
	return &this
}

func (o *JsonNode) GetArray() bool {
	if o == nil || IsNil(o.Array) {
		var ret bool
		return ret
	}
	return *o.Array
}

func (o *JsonNode) GetArrayOk() (*bool, bool) {
	if o == nil || IsNil(o.Array) {
		return nil, false
	}
	return o.Array, true
}

func (o *JsonNode) HasArray() bool {
	if o != nil && !IsNil(o.Array) {
		return true
	}

	return false
}

func (o *JsonNode) SetArray(v bool) {
	o.Array = &v
}

func (o *JsonNode) GetBigDecimal() bool {
	if o == nil || IsNil(o.BigDecimal) {
		var ret bool
		return ret
	}
	return *o.BigDecimal
}

func (o *JsonNode) GetBigDecimalOk() (*bool, bool) {
	if o == nil || IsNil(o.BigDecimal) {
		return nil, false
	}
	return o.BigDecimal, true
}

func (o *JsonNode) HasBigDecimal() bool {
	if o != nil && !IsNil(o.BigDecimal) {
		return true
	}

	return false
}

func (o *JsonNode) SetBigDecimal(v bool) {
	o.BigDecimal = &v
}

func (o *JsonNode) GetBigInteger() bool {
	if o == nil || IsNil(o.BigInteger) {
		var ret bool
		return ret
	}
	return *o.BigInteger
}

func (o *JsonNode) GetBigIntegerOk() (*bool, bool) {
	if o == nil || IsNil(o.BigInteger) {
		return nil, false
	}
	return o.BigInteger, true
}

func (o *JsonNode) HasBigInteger() bool {
	if o != nil && !IsNil(o.BigInteger) {
		return true
	}

	return false
}

func (o *JsonNode) SetBigInteger(v bool) {
	o.BigInteger = &v
}

func (o *JsonNode) GetBinary() bool {
	if o == nil || IsNil(o.Binary) {
		var ret bool
		return ret
	}
	return *o.Binary
}

func (o *JsonNode) GetBinaryOk() (*bool, bool) {
	if o == nil || IsNil(o.Binary) {
		return nil, false
	}
	return o.Binary, true
}

func (o *JsonNode) HasBinary() bool {
	if o != nil && !IsNil(o.Binary) {
		return true
	}

	return false
}

func (o *JsonNode) SetBinary(v bool) {
	o.Binary = &v
}

func (o *JsonNode) GetBoolean() bool {
	if o == nil || IsNil(o.Boolean) {
		var ret bool
		return ret
	}
	return *o.Boolean
}

func (o *JsonNode) GetBooleanOk() (*bool, bool) {
	if o == nil || IsNil(o.Boolean) {
		return nil, false
	}
	return o.Boolean, true
}

func (o *JsonNode) HasBoolean() bool {
	if o != nil && !IsNil(o.Boolean) {
		return true
	}

	return false
}

func (o *JsonNode) SetBoolean(v bool) {
	o.Boolean = &v
}

func (o *JsonNode) GetContainer() bool {
	if o == nil || IsNil(o.Container) {
		var ret bool
		return ret
	}
	return *o.Container
}

func (o *JsonNode) GetContainerOk() (*bool, bool) {
	if o == nil || IsNil(o.Container) {
		return nil, false
	}
	return o.Container, true
}

func (o *JsonNode) HasContainer() bool {
	if o != nil && !IsNil(o.Container) {
		return true
	}

	return false
}

func (o *JsonNode) SetContainer(v bool) {
	o.Container = &v
}

func (o *JsonNode) GetDouble() bool {
	if o == nil || IsNil(o.Double) {
		var ret bool
		return ret
	}
	return *o.Double
}

func (o *JsonNode) GetDoubleOk() (*bool, bool) {
	if o == nil || IsNil(o.Double) {
		return nil, false
	}
	return o.Double, true
}

func (o *JsonNode) HasDouble() bool {
	if o != nil && !IsNil(o.Double) {
		return true
	}

	return false
}

func (o *JsonNode) SetDouble(v bool) {
	o.Double = &v
}

func (o *JsonNode) GetEmbeddedValue() bool {
	if o == nil || IsNil(o.EmbeddedValue) {
		var ret bool
		return ret
	}
	return *o.EmbeddedValue
}

func (o *JsonNode) GetEmbeddedValueOk() (*bool, bool) {
	if o == nil || IsNil(o.EmbeddedValue) {
		return nil, false
	}
	return o.EmbeddedValue, true
}

func (o *JsonNode) HasEmbeddedValue() bool {
	if o != nil && !IsNil(o.EmbeddedValue) {
		return true
	}

	return false
}

func (o *JsonNode) SetEmbeddedValue(v bool) {
	o.EmbeddedValue = &v
}

func (o *JsonNode) GetEmpty() bool {
	if o == nil || IsNil(o.Empty) {
		var ret bool
		return ret
	}
	return *o.Empty
}

func (o *JsonNode) GetEmptyOk() (*bool, bool) {
	if o == nil || IsNil(o.Empty) {
		return nil, false
	}
	return o.Empty, true
}

func (o *JsonNode) HasEmpty() bool {
	if o != nil && !IsNil(o.Empty) {
		return true
	}

	return false
}

func (o *JsonNode) SetEmpty(v bool) {
	o.Empty = &v
}

func (o *JsonNode) GetFloat() bool {
	if o == nil || IsNil(o.Float) {
		var ret bool
		return ret
	}
	return *o.Float
}

func (o *JsonNode) GetFloatOk() (*bool, bool) {
	if o == nil || IsNil(o.Float) {
		return nil, false
	}
	return o.Float, true
}

func (o *JsonNode) HasFloat() bool {
	if o != nil && !IsNil(o.Float) {
		return true
	}

	return false
}

func (o *JsonNode) SetFloat(v bool) {
	o.Float = &v
}

func (o *JsonNode) GetFloatingPointNumber() bool {
	if o == nil || IsNil(o.FloatingPointNumber) {
		var ret bool
		return ret
	}
	return *o.FloatingPointNumber
}

func (o *JsonNode) GetFloatingPointNumberOk() (*bool, bool) {
	if o == nil || IsNil(o.FloatingPointNumber) {
		return nil, false
	}
	return o.FloatingPointNumber, true
}

func (o *JsonNode) HasFloatingPointNumber() bool {
	if o != nil && !IsNil(o.FloatingPointNumber) {
		return true
	}

	return false
}

func (o *JsonNode) SetFloatingPointNumber(v bool) {
	o.FloatingPointNumber = &v
}

func (o *JsonNode) GetInt() bool {
	if o == nil || IsNil(o.Int) {
		var ret bool
		return ret
	}
	return *o.Int
}

func (o *JsonNode) GetIntOk() (*bool, bool) {
	if o == nil || IsNil(o.Int) {
		return nil, false
	}
	return o.Int, true
}

func (o *JsonNode) HasInt() bool {
	if o != nil && !IsNil(o.Int) {
		return true
	}

	return false
}

func (o *JsonNode) SetInt(v bool) {
	o.Int = &v
}

func (o *JsonNode) GetIntegralNumber() bool {
	if o == nil || IsNil(o.IntegralNumber) {
		var ret bool
		return ret
	}
	return *o.IntegralNumber
}

func (o *JsonNode) GetIntegralNumberOk() (*bool, bool) {
	if o == nil || IsNil(o.IntegralNumber) {
		return nil, false
	}
	return o.IntegralNumber, true
}

func (o *JsonNode) HasIntegralNumber() bool {
	if o != nil && !IsNil(o.IntegralNumber) {
		return true
	}

	return false
}

func (o *JsonNode) SetIntegralNumber(v bool) {
	o.IntegralNumber = &v
}

func (o *JsonNode) GetLong() bool {
	if o == nil || IsNil(o.Long) {
		var ret bool
		return ret
	}
	return *o.Long
}

func (o *JsonNode) GetLongOk() (*bool, bool) {
	if o == nil || IsNil(o.Long) {
		return nil, false
	}
	return o.Long, true
}

func (o *JsonNode) HasLong() bool {
	if o != nil && !IsNil(o.Long) {
		return true
	}

	return false
}

func (o *JsonNode) SetLong(v bool) {
	o.Long = &v
}

func (o *JsonNode) GetMissingNode() bool {
	if o == nil || IsNil(o.MissingNode) {
		var ret bool
		return ret
	}
	return *o.MissingNode
}

func (o *JsonNode) GetMissingNodeOk() (*bool, bool) {
	if o == nil || IsNil(o.MissingNode) {
		return nil, false
	}
	return o.MissingNode, true
}

func (o *JsonNode) HasMissingNode() bool {
	if o != nil && !IsNil(o.MissingNode) {
		return true
	}

	return false
}

func (o *JsonNode) SetMissingNode(v bool) {
	o.MissingNode = &v
}

func (o *JsonNode) GetNodeType() string {
	if o == nil || IsNil(o.NodeType) {
		var ret string
		return ret
	}
	return *o.NodeType
}

func (o *JsonNode) GetNodeTypeOk() (*string, bool) {
	if o == nil || IsNil(o.NodeType) {
		return nil, false
	}
	return o.NodeType, true
}

func (o *JsonNode) HasNodeType() bool {
	if o != nil && !IsNil(o.NodeType) {
		return true
	}

	return false
}

func (o *JsonNode) SetNodeType(v string) {
	o.NodeType = &v
}

func (o *JsonNode) GetNull() bool {
	if o == nil || IsNil(o.Null) {
		var ret bool
		return ret
	}
	return *o.Null
}

func (o *JsonNode) GetNullOk() (*bool, bool) {
	if o == nil || IsNil(o.Null) {
		return nil, false
	}
	return o.Null, true
}

func (o *JsonNode) HasNull() bool {
	if o != nil && !IsNil(o.Null) {
		return true
	}

	return false
}

func (o *JsonNode) SetNull(v bool) {
	o.Null = &v
}

func (o *JsonNode) GetNumber() bool {
	if o == nil || IsNil(o.Number) {
		var ret bool
		return ret
	}
	return *o.Number
}

func (o *JsonNode) GetNumberOk() (*bool, bool) {
	if o == nil || IsNil(o.Number) {
		return nil, false
	}
	return o.Number, true
}

func (o *JsonNode) HasNumber() bool {
	if o != nil && !IsNil(o.Number) {
		return true
	}

	return false
}

func (o *JsonNode) SetNumber(v bool) {
	o.Number = &v
}

func (o *JsonNode) GetObject() bool {
	if o == nil || IsNil(o.Object) {
		var ret bool
		return ret
	}
	return *o.Object
}

func (o *JsonNode) GetObjectOk() (*bool, bool) {
	if o == nil || IsNil(o.Object) {
		return nil, false
	}
	return o.Object, true
}

func (o *JsonNode) HasObject() bool {
	if o != nil && !IsNil(o.Object) {
		return true
	}

	return false
}

func (o *JsonNode) SetObject(v bool) {
	o.Object = &v
}

func (o *JsonNode) GetPojo() bool {
	if o == nil || IsNil(o.Pojo) {
		var ret bool
		return ret
	}
	return *o.Pojo
}

func (o *JsonNode) GetPojoOk() (*bool, bool) {
	if o == nil || IsNil(o.Pojo) {
		return nil, false
	}
	return o.Pojo, true
}

func (o *JsonNode) HasPojo() bool {
	if o != nil && !IsNil(o.Pojo) {
		return true
	}

	return false
}

func (o *JsonNode) SetPojo(v bool) {
	o.Pojo = &v
}

func (o *JsonNode) GetShort() bool {
	if o == nil || IsNil(o.Short) {
		var ret bool
		return ret
	}
	return *o.Short
}

func (o *JsonNode) GetShortOk() (*bool, bool) {
	if o == nil || IsNil(o.Short) {
		return nil, false
	}
	return o.Short, true
}

func (o *JsonNode) HasShort() bool {
	if o != nil && !IsNil(o.Short) {
		return true
	}

	return false
}

func (o *JsonNode) SetShort(v bool) {
	o.Short = &v
}

func (o *JsonNode) GetString() bool {
	if o == nil || IsNil(o.String) {
		var ret bool
		return ret
	}
	return *o.String
}

func (o *JsonNode) GetStringOk() (*bool, bool) {
	if o == nil || IsNil(o.String) {
		return nil, false
	}
	return o.String, true
}

func (o *JsonNode) HasString() bool {
	if o != nil && !IsNil(o.String) {
		return true
	}

	return false
}

func (o *JsonNode) SetString(v bool) {
	o.String = &v
}

func (o *JsonNode) GetTextual() bool {
	if o == nil || IsNil(o.Textual) {
		var ret bool
		return ret
	}
	return *o.Textual
}

func (o *JsonNode) GetTextualOk() (*bool, bool) {
	if o == nil || IsNil(o.Textual) {
		return nil, false
	}
	return o.Textual, true
}

func (o *JsonNode) HasTextual() bool {
	if o != nil && !IsNil(o.Textual) {
		return true
	}

	return false
}

func (o *JsonNode) SetTextual(v bool) {
	o.Textual = &v
}

func (o *JsonNode) GetValueNode() bool {
	if o == nil || IsNil(o.ValueNode) {
		var ret bool
		return ret
	}
	return *o.ValueNode
}

func (o *JsonNode) GetValueNodeOk() (*bool, bool) {
	if o == nil || IsNil(o.ValueNode) {
		return nil, false
	}
	return o.ValueNode, true
}

func (o *JsonNode) HasValueNode() bool {
	if o != nil && !IsNil(o.ValueNode) {
		return true
	}

	return false
}

func (o *JsonNode) SetValueNode(v bool) {
	o.ValueNode = &v
}

func (o JsonNode) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o JsonNode) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.Array) {
		toSerialize["array"] = o.Array
	}
	if !IsNil(o.BigDecimal) {
		toSerialize["bigDecimal"] = o.BigDecimal
	}
	if !IsNil(o.BigInteger) {
		toSerialize["bigInteger"] = o.BigInteger
	}
	if !IsNil(o.Binary) {
		toSerialize["binary"] = o.Binary
	}
	if !IsNil(o.Boolean) {
		toSerialize["boolean"] = o.Boolean
	}
	if !IsNil(o.Container) {
		toSerialize["container"] = o.Container
	}
	if !IsNil(o.Double) {
		toSerialize["double"] = o.Double
	}
	if !IsNil(o.EmbeddedValue) {
		toSerialize["embeddedValue"] = o.EmbeddedValue
	}
	if !IsNil(o.Empty) {
		toSerialize["empty"] = o.Empty
	}
	if !IsNil(o.Float) {
		toSerialize["float"] = o.Float
	}
	if !IsNil(o.FloatingPointNumber) {
		toSerialize["floatingPointNumber"] = o.FloatingPointNumber
	}
	if !IsNil(o.Int) {
		toSerialize["int"] = o.Int
	}
	if !IsNil(o.IntegralNumber) {
		toSerialize["integralNumber"] = o.IntegralNumber
	}
	if !IsNil(o.Long) {
		toSerialize["long"] = o.Long
	}
	if !IsNil(o.MissingNode) {
		toSerialize["missingNode"] = o.MissingNode
	}
	if !IsNil(o.NodeType) {
		toSerialize["nodeType"] = o.NodeType
	}
	if !IsNil(o.Null) {
		toSerialize["null"] = o.Null
	}
	if !IsNil(o.Number) {
		toSerialize["number"] = o.Number
	}
	if !IsNil(o.Object) {
		toSerialize["object"] = o.Object
	}
	if !IsNil(o.Pojo) {
		toSerialize["pojo"] = o.Pojo
	}
	if !IsNil(o.Short) {
		toSerialize["short"] = o.Short
	}
	if !IsNil(o.String) {
		toSerialize["string"] = o.String
	}
	if !IsNil(o.Textual) {
		toSerialize["textual"] = o.Textual
	}
	if !IsNil(o.ValueNode) {
		toSerialize["valueNode"] = o.ValueNode
	}
	return toSerialize, nil
}

type NullableJsonNode struct {
	value *JsonNode
	isSet bool
}

func (v NullableJsonNode) Get() *JsonNode {
	return v.value
}

func (v *NullableJsonNode) Set(val *JsonNode) {
	v.value = val
	v.isSet = true
}

func (v NullableJsonNode) IsSet() bool {
	return v.isSet
}

func (v *NullableJsonNode) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableJsonNode(val *JsonNode) *NullableJsonNode {
	return &NullableJsonNode{value: val, isSet: true}
}

func (v NullableJsonNode) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableJsonNode) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
