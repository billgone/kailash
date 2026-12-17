/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';
import type { SlotCredentials } from './SlotCredentials';
import {
    SlotCredentialsFromJSON,
    SlotCredentialsFromJSONTyped,
    SlotCredentialsToJSON,
    SlotCredentialsToJSONTyped,
} from './SlotCredentials';
import type { RedisPinnedSeedSpec } from './RedisPinnedSeedSpec';
import {
    RedisPinnedSeedSpecFromJSON,
    RedisPinnedSeedSpecFromJSONTyped,
    RedisPinnedSeedSpecToJSON,
    RedisPinnedSeedSpecToJSONTyped,
} from './RedisPinnedSeedSpec';

export interface RedisPinnedSlotSpec {

    callerApp: string;

    callerRun: string;

    category?: string;

    precreateResource?: boolean;

    requestedCredentials?: SlotCredentials;

    seed?: RedisPinnedSeedSpec;

    timeoutSeconds: number;

    version?: string;
}

export function instanceOfRedisPinnedSlotSpec(value: object): value is RedisPinnedSlotSpec {
    if (!('callerApp' in value) || value['callerApp'] === undefined) return false;
    if (!('callerRun' in value) || value['callerRun'] === undefined) return false;
    if (!('timeoutSeconds' in value) || value['timeoutSeconds'] === undefined) return false;
    return true;
}

export function RedisPinnedSlotSpecFromJSON(json: any): RedisPinnedSlotSpec {
    return RedisPinnedSlotSpecFromJSONTyped(json, false);
}

export function RedisPinnedSlotSpecFromJSONTyped(json: any, ignoreDiscriminator: boolean): RedisPinnedSlotSpec {
    if (json == null) {
        return json;
    }
    return {

        'callerApp': json['callerApp'],
        'callerRun': json['callerRun'],
        'category': json['category'] == null ? undefined : json['category'],
        'precreateResource': json['precreateResource'] == null ? undefined : json['precreateResource'],
        'requestedCredentials': json['requestedCredentials'] == null ? undefined : SlotCredentialsFromJSON(json['requestedCredentials']),
        'seed': json['seed'] == null ? undefined : RedisPinnedSeedSpecFromJSON(json['seed']),
        'timeoutSeconds': json['timeoutSeconds'],
        'version': json['version'] == null ? undefined : json['version'],
    };
}

export function RedisPinnedSlotSpecToJSON(json: any): RedisPinnedSlotSpec {
    return RedisPinnedSlotSpecToJSONTyped(json, false);
}

export function RedisPinnedSlotSpecToJSONTyped(value?: RedisPinnedSlotSpec | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'callerApp': value['callerApp'],
        'callerRun': value['callerRun'],
        'category': value['category'],
        'precreateResource': value['precreateResource'],
        'requestedCredentials': SlotCredentialsToJSON(value['requestedCredentials']),
        'seed': RedisPinnedSeedSpecToJSON(value['seed']),
        'timeoutSeconds': value['timeoutSeconds'],
        'version': value['version'],
    };
}
