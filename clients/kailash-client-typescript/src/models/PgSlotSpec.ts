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
import type { PgSeedSpec } from './PgSeedSpec';
import {
    PgSeedSpecFromJSON,
    PgSeedSpecFromJSONTyped,
    PgSeedSpecToJSON,
    PgSeedSpecToJSONTyped,
} from './PgSeedSpec';
import type { SlotCredentials } from './SlotCredentials';
import {
    SlotCredentialsFromJSON,
    SlotCredentialsFromJSONTyped,
    SlotCredentialsToJSON,
    SlotCredentialsToJSONTyped,
} from './SlotCredentials';

export interface PgSlotSpec {

    callerApp: string;

    callerRun: string;

    category?: string;

    createSchemaPrivilege?: boolean;

    pool?: PoolSpec;

    precreateResource?: boolean;

    requestedCredentials?: SlotCredentials;

    schemaSuffix: string;

    seed?: PgSeedSpec;

    timeoutSeconds: number;

    version?: string;
}

export function instanceOfPgSlotSpec(value: object): value is PgSlotSpec {
    if (!('callerApp' in value) || value['callerApp'] === undefined) return false;
    if (!('callerRun' in value) || value['callerRun'] === undefined) return false;
    if (!('schemaSuffix' in value) || value['schemaSuffix'] === undefined) return false;
    if (!('timeoutSeconds' in value) || value['timeoutSeconds'] === undefined) return false;
    return true;
}

export function PgSlotSpecFromJSON(json: any): PgSlotSpec {
    return PgSlotSpecFromJSONTyped(json, false);
}

export function PgSlotSpecFromJSONTyped(json: any, ignoreDiscriminator: boolean): PgSlotSpec {
    if (json == null) {
        return json;
    }
    return {

        'callerApp': json['callerApp'],
        'callerRun': json['callerRun'],
        'category': json['category'] == null ? undefined : json['category'],
        'createSchemaPrivilege': json['createSchemaPrivilege'] == null ? undefined : json['createSchemaPrivilege'],
        'pool': json['pool'] == null ? undefined : PoolSpecFromJSON(json['pool']),
        'precreateResource': json['precreateResource'] == null ? undefined : json['precreateResource'],
        'requestedCredentials': json['requestedCredentials'] == null ? undefined : SlotCredentialsFromJSON(json['requestedCredentials']),
        'schemaSuffix': json['schemaSuffix'],
        'seed': json['seed'] == null ? undefined : PgSeedSpecFromJSON(json['seed']),
        'timeoutSeconds': json['timeoutSeconds'],
        'version': json['version'] == null ? undefined : json['version'],
    };
}

export function PgSlotSpecToJSON(json: any): PgSlotSpec {
    return PgSlotSpecToJSONTyped(json, false);
}

export function PgSlotSpecToJSONTyped(value?: PgSlotSpec | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'callerApp': value['callerApp'],
        'callerRun': value['callerRun'],
        'category': value['category'],
        'createSchemaPrivilege': value['createSchemaPrivilege'],
        'pool': PoolSpecToJSON(value['pool']),
        'precreateResource': value['precreateResource'],
        'requestedCredentials': SlotCredentialsToJSON(value['requestedCredentials']),
        'schemaSuffix': value['schemaSuffix'],
        'seed': PgSeedSpecToJSON(value['seed']),
        'timeoutSeconds': value['timeoutSeconds'],
        'version': value['version'],
    };
}
