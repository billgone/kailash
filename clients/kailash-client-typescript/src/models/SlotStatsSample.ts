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

export interface SlotStatsSample {

    agentId?: string;

    category?: string;

    docCount?: number;

    extra?: JsonNode;

    owner?: string;

    sampledAt?: Date;

    sizeBytes?: string;

    slotId?: string;

    tenantId?: string;
}

export function instanceOfSlotStatsSample(value: object): value is SlotStatsSample {
    return true;
}

export function SlotStatsSampleFromJSON(json: any): SlotStatsSample {
    return SlotStatsSampleFromJSONTyped(json, false);
}

export function SlotStatsSampleFromJSONTyped(json: any, ignoreDiscriminator: boolean): SlotStatsSample {
    if (json == null) {
        return json;
    }
    return {

        'agentId': json['agentId'] == null ? undefined : json['agentId'],
        'category': json['category'] == null ? undefined : json['category'],
        'docCount': json['docCount'] == null ? undefined : json['docCount'],
        'extra': json['extra'] == null ? undefined : JsonNodeFromJSON(json['extra']),
        'owner': json['owner'] == null ? undefined : json['owner'],
        'sampledAt': json['sampledAt'] == null ? undefined : (new Date(json['sampledAt'])),
        'sizeBytes': json['sizeBytes'] == null ? undefined : json['sizeBytes'],
        'slotId': json['slotId'] == null ? undefined : json['slotId'],
        'tenantId': json['tenantId'] == null ? undefined : json['tenantId'],
    };
}

export function SlotStatsSampleToJSON(json: any): SlotStatsSample {
    return SlotStatsSampleToJSONTyped(json, false);
}

export function SlotStatsSampleToJSONTyped(value?: SlotStatsSample | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'agentId': value['agentId'],
        'category': value['category'],
        'docCount': value['docCount'],
        'extra': JsonNodeToJSON(value['extra']),
        'owner': value['owner'],
        'sampledAt': value['sampledAt'] == null ? value['sampledAt'] : value['sampledAt'].toISOString(),
        'sizeBytes': value['sizeBytes'],
        'slotId': value['slotId'],
        'tenantId': value['tenantId'],
    };
}
