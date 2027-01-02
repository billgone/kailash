/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';
import type { MysqlSeedSpec } from './MysqlSeedSpec';
import {
    MysqlSeedSpecFromJSON,
    MysqlSeedSpecFromJSONTyped,
    MysqlSeedSpecToJSON,
    MysqlSeedSpecToJSONTyped,
} from './MysqlSeedSpec';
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

export interface MysqlSlotSpec {

    callerApp: string;

    callerRun: string;

    category?: string;

    createSchemaPrivilege?: boolean;

    databaseName?: string;

    pool?: PoolSpec;

    precreateResource?: boolean;

    requestedCredentials?: SlotCredentials;

    seed?: MysqlSeedSpec;

    timeoutSeconds: number;

    version?: string;
}

export function instanceOfMysqlSlotSpec(value: object): value is MysqlSlotSpec {
    if (!('callerApp' in value) || value['callerApp'] === undefined) return false;
    if (!('callerRun' in value) || value['callerRun'] === undefined) return false;
    if (!('timeoutSeconds' in value) || value['timeoutSeconds'] === undefined) return false;
    return true;
}

export function MysqlSlotSpecFromJSON(json: any): MysqlSlotSpec {
    return MysqlSlotSpecFromJSONTyped(json, false);
}

export function MysqlSlotSpecFromJSONTyped(json: any, ignoreDiscriminator: boolean): MysqlSlotSpec {
    if (json == null) {
        return json;
    }
    return {

        'callerApp': json['callerApp'],
        'callerRun': json['callerRun'],
        'category': json['category'] == null ? undefined : json['category'],
        'createSchemaPrivilege': json['createSchemaPrivilege'] == null ? undefined : json['createSchemaPrivilege'],
        'databaseName': json['databaseName'] == null ? undefined : json['databaseName'],
        'pool': json['pool'] == null ? undefined : PoolSpecFromJSON(json['pool']),
        'precreateResource': json['precreateResource'] == null ? undefined : json['precreateResource'],
        'requestedCredentials': json['requestedCredentials'] == null ? undefined : SlotCredentialsFromJSON(json['requestedCredentials']),
        'seed': json['seed'] == null ? undefined : MysqlSeedSpecFromJSON(json['seed']),
        'timeoutSeconds': json['timeoutSeconds'],
        'version': json['version'] == null ? undefined : json['version'],
    };
}

export function MysqlSlotSpecToJSON(json: any): MysqlSlotSpec {
    return MysqlSlotSpecToJSONTyped(json, false);
}

export function MysqlSlotSpecToJSONTyped(value?: MysqlSlotSpec | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'callerApp': value['callerApp'],
        'callerRun': value['callerRun'],
        'category': value['category'],
        'createSchemaPrivilege': value['createSchemaPrivilege'],
        'databaseName': value['databaseName'],
        'pool': PoolSpecToJSON(value['pool']),
        'precreateResource': value['precreateResource'],
        'requestedCredentials': SlotCredentialsToJSON(value['requestedCredentials']),
        'seed': MysqlSeedSpecToJSON(value['seed']),
        'timeoutSeconds': value['timeoutSeconds'],
        'version': value['version'],
    };
}
