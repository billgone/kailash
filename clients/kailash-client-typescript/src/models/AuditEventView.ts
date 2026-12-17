/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';
import type { JsonNode } from './JsonNode';
import {
    JsonNodeFromJSON,
    JsonNodeFromJSONTyped,
    JsonNodeToJSON,
    JsonNodeToJSONTyped,
} from './JsonNode';

export interface AuditEventView {

    agentId?: string;

    callerApp?: string;

    callerRun?: string;

    category?: string;

    detail?: JsonNode;

    durationMs?: number;

    eventType?: string;

    executionPool?: string;

    failureReason?: string;

    id?: number;

    occurredAt?: Date;

    operator?: string;

    outcome?: string;

    ownerUserId?: string;

    resourceName?: string;

    slotId?: string;

    slotLifetimeMs?: number;

    snapshotId?: string;

    tenantId?: string;

    triggerSource?: string;
}

export function instanceOfAuditEventView(value: object): value is AuditEventView {
    return true;
}

export function AuditEventViewFromJSON(json: any): AuditEventView {
    return AuditEventViewFromJSONTyped(json, false);
}

export function AuditEventViewFromJSONTyped(json: any, ignoreDiscriminator: boolean): AuditEventView {
    if (json == null) {
        return json;
    }
    return {

        'agentId': json['agentId'] == null ? undefined : json['agentId'],
        'callerApp': json['callerApp'] == null ? undefined : json['callerApp'],
        'callerRun': json['callerRun'] == null ? undefined : json['callerRun'],
        'category': json['category'] == null ? undefined : json['category'],
        'detail': json['detail'] == null ? undefined : JsonNodeFromJSON(json['detail']),
        'durationMs': json['durationMs'] == null ? undefined : json['durationMs'],
        'eventType': json['eventType'] == null ? undefined : json['eventType'],
        'executionPool': json['executionPool'] == null ? undefined : json['executionPool'],
        'failureReason': json['failureReason'] == null ? undefined : json['failureReason'],
        'id': json['id'] == null ? undefined : json['id'],
        'occurredAt': json['occurredAt'] == null ? undefined : (new Date(json['occurredAt'])),
        'operator': json['operator'] == null ? undefined : json['operator'],
        'outcome': json['outcome'] == null ? undefined : json['outcome'],
        'ownerUserId': json['ownerUserId'] == null ? undefined : json['ownerUserId'],
        'resourceName': json['resourceName'] == null ? undefined : json['resourceName'],
        'slotId': json['slotId'] == null ? undefined : json['slotId'],
        'slotLifetimeMs': json['slotLifetimeMs'] == null ? undefined : json['slotLifetimeMs'],
        'snapshotId': json['snapshotId'] == null ? undefined : json['snapshotId'],
        'tenantId': json['tenantId'] == null ? undefined : json['tenantId'],
        'triggerSource': json['triggerSource'] == null ? undefined : json['triggerSource'],
    };
}

export function AuditEventViewToJSON(json: any): AuditEventView {
    return AuditEventViewToJSONTyped(json, false);
}

export function AuditEventViewToJSONTyped(value?: AuditEventView | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'agentId': value['agentId'],
        'callerApp': value['callerApp'],
        'callerRun': value['callerRun'],
        'category': value['category'],
        'detail': JsonNodeToJSON(value['detail']),
        'durationMs': value['durationMs'],
        'eventType': value['eventType'],
        'executionPool': value['executionPool'],
        'failureReason': value['failureReason'],
        'id': value['id'],
        'occurredAt': value['occurredAt'] == null ? value['occurredAt'] : value['occurredAt'].toISOString(),
        'operator': value['operator'],
        'outcome': value['outcome'],
        'ownerUserId': value['ownerUserId'],
        'resourceName': value['resourceName'],
        'slotId': value['slotId'],
        'slotLifetimeMs': value['slotLifetimeMs'],
        'snapshotId': value['snapshotId'],
        'tenantId': value['tenantId'],
        'triggerSource': value['triggerSource'],
    };
}
