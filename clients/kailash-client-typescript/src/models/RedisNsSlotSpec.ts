/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';
import type { PoolSpec } from './PoolSpec';
import {
    PoolSpecFromJSON,
    PoolSpecFromJSONTyped,
    PoolSpecToJSON,
    PoolSpecToJSONTyped,
} from './PoolSpec';
import type { SlotCredentials } from './SlotCredentials';
import {
    SlotCredentialsFromJSON,
    SlotCredentialsFromJSONTyped,
    SlotCredentialsToJSON,
    SlotCredentialsToJSONTyped,
} from './SlotCredentials';
import type { RedisNsSeedSpec } from './RedisNsSeedSpec';
import {
    RedisNsSeedSpecFromJSON,
    RedisNsSeedSpecFromJSONTyped,
    RedisNsSeedSpecToJSON,
    RedisNsSeedSpecToJSONTyped,
} from './RedisNsSeedSpec';

export interface RedisNsSlotSpec {

    callerApp: string;

    callerRun: string;

    category?: string;

    pool?: PoolSpec;

    precreateResource?: boolean;

    requestedCredentials?: SlotCredentials;

    seed?: RedisNsSeedSpec;

    timeoutSeconds: number;

    version?: string;
}

export function instanceOfRedisNsSlotSpec(value: object): value is RedisNsSlotSpec {
    if (!('callerApp' in value) || value['callerApp'] === undefined) return false;
    if (!('callerRun' in value) || value['callerRun'] === undefined) return false;
    if (!('timeoutSeconds' in value) || value['timeoutSeconds'] === undefined) return false;
    return true;
}

export function RedisNsSlotSpecFromJSON(json: any): RedisNsSlotSpec {
    return RedisNsSlotSpecFromJSONTyped(json, false);
}

export function RedisNsSlotSpecFromJSONTyped(json: any, ignoreDiscriminator: boolean): RedisNsSlotSpec {
    if (json == null) {
        return json;
    }
    return {

        'callerApp': json['callerApp'],
        'callerRun': json['callerRun'],
        'category': json['category'] == null ? undefined : json['category'],
        'pool': json['pool'] == null ? undefined : PoolSpecFromJSON(json['pool']),
        'precreateResource': json['precreateResource'] == null ? undefined : json['precreateResource'],
        'requestedCredentials': json['requestedCredentials'] == null ? undefined : SlotCredentialsFromJSON(json['requestedCredentials']),
        'seed': json['seed'] == null ? undefined : RedisNsSeedSpecFromJSON(json['seed']),
        'timeoutSeconds': json['timeoutSeconds'],
        'version': json['version'] == null ? undefined : json['version'],
    };
}

export function RedisNsSlotSpecToJSON(json: any): RedisNsSlotSpec {
    return RedisNsSlotSpecToJSONTyped(json, false);
}

export function RedisNsSlotSpecToJSONTyped(value?: RedisNsSlotSpec | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'callerApp': value['callerApp'],
        'callerRun': value['callerRun'],
        'category': value['category'],
        'pool': PoolSpecToJSON(value['pool']),
        'precreateResource': value['precreateResource'],
        'requestedCredentials': SlotCredentialsToJSON(value['requestedCredentials']),
        'seed': RedisNsSeedSpecToJSON(value['seed']),
        'timeoutSeconds': value['timeoutSeconds'],
        'version': value['version'],
    };
}
