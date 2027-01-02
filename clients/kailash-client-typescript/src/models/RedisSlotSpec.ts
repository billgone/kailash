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
import type { RedisSeedSpec } from './RedisSeedSpec';
import {
    RedisSeedSpecFromJSON,
    RedisSeedSpecFromJSONTyped,
    RedisSeedSpecToJSON,
    RedisSeedSpecToJSONTyped,
} from './RedisSeedSpec';

export interface RedisSlotSpec {

    callerApp: string;

    callerRun: string;

    category?: string;

    pool?: PoolSpec;

    precreateResource?: boolean;

    requestedCredentials?: SlotCredentials;

    seed?: RedisSeedSpec;

    timeoutSeconds: number;

    version?: string;
}

export function instanceOfRedisSlotSpec(value: object): value is RedisSlotSpec {
    if (!('callerApp' in value) || value['callerApp'] === undefined) return false;
    if (!('callerRun' in value) || value['callerRun'] === undefined) return false;
    if (!('timeoutSeconds' in value) || value['timeoutSeconds'] === undefined) return false;
    return true;
}

export function RedisSlotSpecFromJSON(json: any): RedisSlotSpec {
    return RedisSlotSpecFromJSONTyped(json, false);
}

export function RedisSlotSpecFromJSONTyped(json: any, ignoreDiscriminator: boolean): RedisSlotSpec {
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
        'seed': json['seed'] == null ? undefined : RedisSeedSpecFromJSON(json['seed']),
        'timeoutSeconds': json['timeoutSeconds'],
        'version': json['version'] == null ? undefined : json['version'],
    };
}

export function RedisSlotSpecToJSON(json: any): RedisSlotSpec {
    return RedisSlotSpecToJSONTyped(json, false);
}

export function RedisSlotSpecToJSONTyped(value?: RedisSlotSpec | null, ignoreDiscriminator: boolean = false): any {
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
        'seed': RedisSeedSpecToJSON(value['seed']),
        'timeoutSeconds': value['timeoutSeconds'],
        'version': value['version'],
    };
}
