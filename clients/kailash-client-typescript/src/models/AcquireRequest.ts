/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';
import type { SlotSpec } from './SlotSpec';
import {
    SlotSpecFromJSON,
    SlotSpecFromJSONTyped,
    SlotSpecToJSON,
    SlotSpecToJSONTyped,
} from './SlotSpec';

export interface AcquireRequest {

    clientId?: string;

    idempotencyKey?: string;

    snapshotId?: string;

    spec: SlotSpec;

    whenFull?: AcquireRequestWhenFullEnum;
}

export const AcquireRequestWhenFullEnum = {
    FailFast: 'FAIL_FAST',
    Wait: 'WAIT'
} as const;
export type AcquireRequestWhenFullEnum = typeof AcquireRequestWhenFullEnum[keyof typeof AcquireRequestWhenFullEnum];

export function instanceOfAcquireRequest(value: object): value is AcquireRequest {
    if (!('spec' in value) || value['spec'] === undefined) return false;
    return true;
}

export function AcquireRequestFromJSON(json: any): AcquireRequest {
    return AcquireRequestFromJSONTyped(json, false);
}

export function AcquireRequestFromJSONTyped(json: any, ignoreDiscriminator: boolean): AcquireRequest {
    if (json == null) {
        return json;
    }
    return {

        'clientId': json['clientId'] == null ? undefined : json['clientId'],
        'idempotencyKey': json['idempotencyKey'] == null ? undefined : json['idempotencyKey'],
        'snapshotId': json['snapshotId'] == null ? undefined : json['snapshotId'],
        'spec': SlotSpecFromJSON(json['spec']),
        'whenFull': json['whenFull'] == null ? undefined : json['whenFull'],
    };
}

export function AcquireRequestToJSON(json: any): AcquireRequest {
    return AcquireRequestToJSONTyped(json, false);
}

export function AcquireRequestToJSONTyped(value?: AcquireRequest | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'clientId': value['clientId'],
        'idempotencyKey': value['idempotencyKey'],
        'snapshotId': value['snapshotId'],
        'spec': SlotSpecToJSON(value['spec']),
        'whenFull': value['whenFull'],
    };
}
