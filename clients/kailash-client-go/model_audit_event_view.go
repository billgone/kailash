package kailashclient

import (
	"encoding/json"
	"time"
)

var _ MappedNullable = &AuditEventView{}

type AuditEventView struct {
	AgentId        *string    `json:"agentId,omitempty"`
	CallerApp      *string    `json:"callerApp,omitempty"`
	CallerRun      *string    `json:"callerRun,omitempty"`
	Category       *string    `json:"category,omitempty"`
	Detail         *JsonNode  `json:"detail,omitempty"`
	DurationMs     *int64     `json:"durationMs,omitempty"`
	EventType      *string    `json:"eventType,omitempty"`
	ExecutionPool  *string    `json:"executionPool,omitempty"`
	FailureReason  *string    `json:"failureReason,omitempty"`
	Id             *int64     `json:"id,omitempty"`
	OccurredAt     *time.Time `json:"occurredAt,omitempty"`
	Operator       *string    `json:"operator,omitempty"`
	Outcome        *string    `json:"outcome,omitempty"`
	OwnerUserId    *string    `json:"ownerUserId,omitempty"`
	ResourceName   *string    `json:"resourceName,omitempty"`
	SlotId         *string    `json:"slotId,omitempty"`
	SlotLifetimeMs *int64     `json:"slotLifetimeMs,omitempty"`
	SnapshotId     *string    `json:"snapshotId,omitempty"`
	TenantId       *string    `json:"tenantId,omitempty"`
	TriggerSource  *string    `json:"triggerSource,omitempty"`
}

func NewAuditEventView() *AuditEventView {
	this := AuditEventView{}
	return &this
}

func NewAuditEventViewWithDefaults() *AuditEventView {
	this := AuditEventView{}
	return &this
}

func (o *AuditEventView) GetAgentId() string {
	if o == nil || IsNil(o.AgentId) {
		var ret string
		return ret
	}
	return *o.AgentId
}

func (o *AuditEventView) GetAgentIdOk() (*string, bool) {
	if o == nil || IsNil(o.AgentId) {
		return nil, false
	}
	return o.AgentId, true
}

func (o *AuditEventView) HasAgentId() bool {
	if o != nil && !IsNil(o.AgentId) {
		return true
	}

	return false
}

func (o *AuditEventView) SetAgentId(v string) {
	o.AgentId = &v
}

func (o *AuditEventView) GetCallerApp() string {
	if o == nil || IsNil(o.CallerApp) {
		var ret string
		return ret
	}
	return *o.CallerApp
}

func (o *AuditEventView) GetCallerAppOk() (*string, bool) {
	if o == nil || IsNil(o.CallerApp) {
		return nil, false
	}
	return o.CallerApp, true
}

func (o *AuditEventView) HasCallerApp() bool {
	if o != nil && !IsNil(o.CallerApp) {
		return true
	}

	return false
}

func (o *AuditEventView) SetCallerApp(v string) {
	o.CallerApp = &v
}

func (o *AuditEventView) GetCallerRun() string {
	if o == nil || IsNil(o.CallerRun) {
		var ret string
		return ret
	}
	return *o.CallerRun
}

func (o *AuditEventView) GetCallerRunOk() (*string, bool) {
	if o == nil || IsNil(o.CallerRun) {
		return nil, false
	}
	return o.CallerRun, true
}

func (o *AuditEventView) HasCallerRun() bool {
	if o != nil && !IsNil(o.CallerRun) {
		return true
	}

	return false
}

func (o *AuditEventView) SetCallerRun(v string) {
	o.CallerRun = &v
}

func (o *AuditEventView) GetCategory() string {
	if o == nil || IsNil(o.Category) {
		var ret string
		return ret
	}
	return *o.Category
}

func (o *AuditEventView) GetCategoryOk() (*string, bool) {
	if o == nil || IsNil(o.Category) {
		return nil, false
	}
	return o.Category, true
}

func (o *AuditEventView) HasCategory() bool {
	if o != nil && !IsNil(o.Category) {
		return true
	}

	return false
}

func (o *AuditEventView) SetCategory(v string) {
	o.Category = &v
}

func (o *AuditEventView) GetDetail() JsonNode {
	if o == nil || IsNil(o.Detail) {
		var ret JsonNode
		return ret
	}
	return *o.Detail
}

func (o *AuditEventView) GetDetailOk() (*JsonNode, bool) {
	if o == nil || IsNil(o.Detail) {
		return nil, false
	}
	return o.Detail, true
}

func (o *AuditEventView) HasDetail() bool {
	if o != nil && !IsNil(o.Detail) {
		return true
	}

	return false
}

func (o *AuditEventView) SetDetail(v JsonNode) {
	o.Detail = &v
}

func (o *AuditEventView) GetDurationMs() int64 {
	if o == nil || IsNil(o.DurationMs) {
		var ret int64
		return ret
	}
	return *o.DurationMs
}

func (o *AuditEventView) GetDurationMsOk() (*int64, bool) {
	if o == nil || IsNil(o.DurationMs) {
		return nil, false
	}
	return o.DurationMs, true
}

func (o *AuditEventView) HasDurationMs() bool {
	if o != nil && !IsNil(o.DurationMs) {
		return true
	}

	return false
}

func (o *AuditEventView) SetDurationMs(v int64) {
	o.DurationMs = &v
}

func (o *AuditEventView) GetEventType() string {
	if o == nil || IsNil(o.EventType) {
		var ret string
		return ret
	}
	return *o.EventType
}

func (o *AuditEventView) GetEventTypeOk() (*string, bool) {
	if o == nil || IsNil(o.EventType) {
		return nil, false
	}
	return o.EventType, true
}

func (o *AuditEventView) HasEventType() bool {
	if o != nil && !IsNil(o.EventType) {
		return true
	}

	return false
}

func (o *AuditEventView) SetEventType(v string) {
	o.EventType = &v
}

func (o *AuditEventView) GetExecutionPool() string {
	if o == nil || IsNil(o.ExecutionPool) {
		var ret string
		return ret
	}
	return *o.ExecutionPool
}

func (o *AuditEventView) GetExecutionPoolOk() (*string, bool) {
	if o == nil || IsNil(o.ExecutionPool) {
		return nil, false
	}
	return o.ExecutionPool, true
}

func (o *AuditEventView) HasExecutionPool() bool {
	if o != nil && !IsNil(o.ExecutionPool) {
		return true
	}

	return false
}

func (o *AuditEventView) SetExecutionPool(v string) {
	o.ExecutionPool = &v
}

func (o *AuditEventView) GetFailureReason() string {
	if o == nil || IsNil(o.FailureReason) {
		var ret string
		return ret
	}
	return *o.FailureReason
}

func (o *AuditEventView) GetFailureReasonOk() (*string, bool) {
	if o == nil || IsNil(o.FailureReason) {
		return nil, false
	}
	return o.FailureReason, true
}

func (o *AuditEventView) HasFailureReason() bool {
	if o != nil && !IsNil(o.FailureReason) {
		return true
	}

	return false
}

func (o *AuditEventView) SetFailureReason(v string) {
	o.FailureReason = &v
}

func (o *AuditEventView) GetId() int64 {
	if o == nil || IsNil(o.Id) {
		var ret int64
		return ret
	}
	return *o.Id
}

func (o *AuditEventView) GetIdOk() (*int64, bool) {
	if o == nil || IsNil(o.Id) {
		return nil, false
	}
	return o.Id, true
}

func (o *AuditEventView) HasId() bool {
	if o != nil && !IsNil(o.Id) {
		return true
	}

	return false
}

func (o *AuditEventView) SetId(v int64) {
	o.Id = &v
}

func (o *AuditEventView) GetOccurredAt() time.Time {
	if o == nil || IsNil(o.OccurredAt) {
		var ret time.Time
		return ret
	}
	return *o.OccurredAt
}

func (o *AuditEventView) GetOccurredAtOk() (*time.Time, bool) {
	if o == nil || IsNil(o.OccurredAt) {
		return nil, false
	}
	return o.OccurredAt, true
}

func (o *AuditEventView) HasOccurredAt() bool {
	if o != nil && !IsNil(o.OccurredAt) {
		return true
	}

	return false
}

func (o *AuditEventView) SetOccurredAt(v time.Time) {
	o.OccurredAt = &v
}

func (o *AuditEventView) GetOperator() string {
	if o == nil || IsNil(o.Operator) {
		var ret string
		return ret
	}
	return *o.Operator
}

func (o *AuditEventView) GetOperatorOk() (*string, bool) {
	if o == nil || IsNil(o.Operator) {
		return nil, false
	}
	return o.Operator, true
}

func (o *AuditEventView) HasOperator() bool {
	if o != nil && !IsNil(o.Operator) {
		return true
	}

	return false
}

func (o *AuditEventView) SetOperator(v string) {
	o.Operator = &v
}

func (o *AuditEventView) GetOutcome() string {
	if o == nil || IsNil(o.Outcome) {
		var ret string
		return ret
	}
	return *o.Outcome
}

func (o *AuditEventView) GetOutcomeOk() (*string, bool) {
	if o == nil || IsNil(o.Outcome) {
		return nil, false
	}
	return o.Outcome, true
}

func (o *AuditEventView) HasOutcome() bool {
	if o != nil && !IsNil(o.Outcome) {
		return true
	}

	return false
}

func (o *AuditEventView) SetOutcome(v string) {
	o.Outcome = &v
}

func (o *AuditEventView) GetOwnerUserId() string {
	if o == nil || IsNil(o.OwnerUserId) {
		var ret string
		return ret
	}
	return *o.OwnerUserId
}

func (o *AuditEventView) GetOwnerUserIdOk() (*string, bool) {
	if o == nil || IsNil(o.OwnerUserId) {
		return nil, false
	}
	return o.OwnerUserId, true
}

func (o *AuditEventView) HasOwnerUserId() bool {
	if o != nil && !IsNil(o.OwnerUserId) {
		return true
	}

	return false
}

func (o *AuditEventView) SetOwnerUserId(v string) {
	o.OwnerUserId = &v
}

func (o *AuditEventView) GetResourceName() string {
	if o == nil || IsNil(o.ResourceName) {
		var ret string
		return ret
	}
	return *o.ResourceName
}

func (o *AuditEventView) GetResourceNameOk() (*string, bool) {
	if o == nil || IsNil(o.ResourceName) {
		return nil, false
	}
	return o.ResourceName, true
}

func (o *AuditEventView) HasResourceName() bool {
	if o != nil && !IsNil(o.ResourceName) {
		return true
	}

	return false
}

func (o *AuditEventView) SetResourceName(v string) {
	o.ResourceName = &v
}

func (o *AuditEventView) GetSlotId() string {
	if o == nil || IsNil(o.SlotId) {
		var ret string
		return ret
	}
	return *o.SlotId
}

func (o *AuditEventView) GetSlotIdOk() (*string, bool) {
	if o == nil || IsNil(o.SlotId) {
		return nil, false
	}
	return o.SlotId, true
}

func (o *AuditEventView) HasSlotId() bool {
	if o != nil && !IsNil(o.SlotId) {
		return true
	}

	return false
}

func (o *AuditEventView) SetSlotId(v string) {
	o.SlotId = &v
}

func (o *AuditEventView) GetSlotLifetimeMs() int64 {
	if o == nil || IsNil(o.SlotLifetimeMs) {
		var ret int64
		return ret
	}
	return *o.SlotLifetimeMs
}

func (o *AuditEventView) GetSlotLifetimeMsOk() (*int64, bool) {
	if o == nil || IsNil(o.SlotLifetimeMs) {
		return nil, false
	}
	return o.SlotLifetimeMs, true
}

func (o *AuditEventView) HasSlotLifetimeMs() bool {
	if o != nil && !IsNil(o.SlotLifetimeMs) {
		return true
	}

	return false
}

func (o *AuditEventView) SetSlotLifetimeMs(v int64) {
	o.SlotLifetimeMs = &v
}

func (o *AuditEventView) GetSnapshotId() string {
	if o == nil || IsNil(o.SnapshotId) {
		var ret string
		return ret
	}
	return *o.SnapshotId
}

func (o *AuditEventView) GetSnapshotIdOk() (*string, bool) {
	if o == nil || IsNil(o.SnapshotId) {
		return nil, false
	}
	return o.SnapshotId, true
}

func (o *AuditEventView) HasSnapshotId() bool {
	if o != nil && !IsNil(o.SnapshotId) {
		return true
	}

	return false
}

func (o *AuditEventView) SetSnapshotId(v string) {
	o.SnapshotId = &v
}

func (o *AuditEventView) GetTenantId() string {
	if o == nil || IsNil(o.TenantId) {
		var ret string
		return ret
	}
	return *o.TenantId
}

func (o *AuditEventView) GetTenantIdOk() (*string, bool) {
	if o == nil || IsNil(o.TenantId) {
		return nil, false
	}
	return o.TenantId, true
}

func (o *AuditEventView) HasTenantId() bool {
	if o != nil && !IsNil(o.TenantId) {
		return true
	}

	return false
}

func (o *AuditEventView) SetTenantId(v string) {
	o.TenantId = &v
}

func (o *AuditEventView) GetTriggerSource() string {
	if o == nil || IsNil(o.TriggerSource) {
		var ret string
		return ret
	}
	return *o.TriggerSource
}

func (o *AuditEventView) GetTriggerSourceOk() (*string, bool) {
	if o == nil || IsNil(o.TriggerSource) {
		return nil, false
	}
	return o.TriggerSource, true
}

func (o *AuditEventView) HasTriggerSource() bool {
	if o != nil && !IsNil(o.TriggerSource) {
		return true
	}

	return false
}

func (o *AuditEventView) SetTriggerSource(v string) {
	o.TriggerSource = &v
}

func (o AuditEventView) MarshalJSON() ([]byte, error) {
	toSerialize, err := o.ToMap()
	if err != nil {
		return []byte{}, err
	}
	return json.Marshal(toSerialize)
}

func (o AuditEventView) ToMap() (map[string]interface{}, error) {
	toSerialize := map[string]interface{}{}
	if !IsNil(o.AgentId) {
		toSerialize["agentId"] = o.AgentId
	}
	if !IsNil(o.CallerApp) {
		toSerialize["callerApp"] = o.CallerApp
	}
	if !IsNil(o.CallerRun) {
		toSerialize["callerRun"] = o.CallerRun
	}
	if !IsNil(o.Category) {
		toSerialize["category"] = o.Category
	}
	if !IsNil(o.Detail) {
		toSerialize["detail"] = o.Detail
	}
	if !IsNil(o.DurationMs) {
		toSerialize["durationMs"] = o.DurationMs
	}
	if !IsNil(o.EventType) {
		toSerialize["eventType"] = o.EventType
	}
	if !IsNil(o.ExecutionPool) {
		toSerialize["executionPool"] = o.ExecutionPool
	}
	if !IsNil(o.FailureReason) {
		toSerialize["failureReason"] = o.FailureReason
	}
	if !IsNil(o.Id) {
		toSerialize["id"] = o.Id
	}
	if !IsNil(o.OccurredAt) {
		toSerialize["occurredAt"] = o.OccurredAt
	}
	if !IsNil(o.Operator) {
		toSerialize["operator"] = o.Operator
	}
	if !IsNil(o.Outcome) {
		toSerialize["outcome"] = o.Outcome
	}
	if !IsNil(o.OwnerUserId) {
		toSerialize["ownerUserId"] = o.OwnerUserId
	}
	if !IsNil(o.ResourceName) {
		toSerialize["resourceName"] = o.ResourceName
	}
	if !IsNil(o.SlotId) {
		toSerialize["slotId"] = o.SlotId
	}
	if !IsNil(o.SlotLifetimeMs) {
		toSerialize["slotLifetimeMs"] = o.SlotLifetimeMs
	}
	if !IsNil(o.SnapshotId) {
		toSerialize["snapshotId"] = o.SnapshotId
	}
	if !IsNil(o.TenantId) {
		toSerialize["tenantId"] = o.TenantId
	}
	if !IsNil(o.TriggerSource) {
		toSerialize["triggerSource"] = o.TriggerSource
	}
	return toSerialize, nil
}

type NullableAuditEventView struct {
	value *AuditEventView
	isSet bool
}

func (v NullableAuditEventView) Get() *AuditEventView {
	return v.value
}

func (v *NullableAuditEventView) Set(val *AuditEventView) {
	v.value = val
	v.isSet = true
}

func (v NullableAuditEventView) IsSet() bool {
	return v.isSet
}

func (v *NullableAuditEventView) Unset() {
	v.value = nil
	v.isSet = false
}

func NewNullableAuditEventView(val *AuditEventView) *NullableAuditEventView {
	return &NullableAuditEventView{value: val, isSet: true}
}

func (v NullableAuditEventView) MarshalJSON() ([]byte, error) {
	return json.Marshal(v.value)
}

func (v *NullableAuditEventView) UnmarshalJSON(src []byte) error {
	v.isSet = true
	return json.Unmarshal(src, &v.value)
}
