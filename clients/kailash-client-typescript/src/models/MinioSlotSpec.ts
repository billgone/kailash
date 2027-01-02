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
import type { MinioSeedSpec } from './MinioSeedSpec';
import {
    MinioSeedSpecFromJSON,
    MinioSeedSpecFromJSONTyped,
    MinioSeedSpecToJSON,
    MinioSeedSpecToJSONTyped,
} from './MinioSeedSpec';

export interface MinioSlotSpec {

    bucket?: string;

    callerApp: string;

    callerRun: string;

    category?: string;

    pool?: PoolSpec;

    precreateResource?: boolean;

    requestedCredentials?: SlotCredentials;

    seed?: MinioSeedSpec;

    timeoutSeconds: number;

    version?: string;
}

export function instanceOfMinioSlotSpec(value: object): value is MinioSlotSpec {
    if (!('callerApp' in value) || value['callerApp'] === undefined) return false;
    if (!('callerRun' in value) || value['callerRun'] === undefined) return false;
    if (!('timeoutSeconds' in value) || value['timeoutSeconds'] === undefined) return false;
    return true;
}

export function MinioSlotSpecFromJSON(json: any): MinioSlotSpec {
    return MinioSlotSpecFromJSONTyped(json, false);
}

export function MinioSlotSpecFromJSONTyped(json: any, ignoreDiscriminator: boolean): MinioSlotSpec {
    if (json == null) {
        return json;
    }
    return {

        'bucket': json['bucket'] == null ? undefined : json['bucket'],
        'callerApp': json['callerApp'],
        'callerRun': json['callerRun'],
        'category': json['category'] == null ? undefined : json['category'],
        'pool': json['pool'] == null ? undefined : PoolSpecFromJSON(json['pool']),
        'precreateResource': json['precreateResource'] == null ? undefined : json['precreateResource'],
        'requestedCredentials': json['requestedCredentials'] == null ? undefined : SlotCredentialsFromJSON(json['requestedCredentials']),
        'seed': json['seed'] == null ? undefined : MinioSeedSpecFromJSON(json['seed']),
        'timeoutSeconds': json['timeoutSeconds'],
        'version': json['version'] == null ? undefined : json['version'],
    };
}

export function MinioSlotSpecToJSON(json: any): MinioSlotSpec {
    return MinioSlotSpecToJSONTyped(json, false);
}

export function MinioSlotSpecToJSONTyped(value?: MinioSlotSpec | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'bucket': value['bucket'],
        'callerApp': value['callerApp'],
        'callerRun': value['callerRun'],
        'category': value['category'],
        'pool': PoolSpecToJSON(value['pool']),
        'precreateResource': value['precreateResource'],
        'requestedCredentials': SlotCredentialsToJSON(value['requestedCredentials']),
        'seed': MinioSeedSpecToJSON(value['seed']),
        'timeoutSeconds': value['timeoutSeconds'],
        'version': value['version'],
    };
}
