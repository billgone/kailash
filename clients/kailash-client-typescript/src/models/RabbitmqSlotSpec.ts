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
import type { RabbitmqSeedSpec } from './RabbitmqSeedSpec';
import {
    RabbitmqSeedSpecFromJSON,
    RabbitmqSeedSpecFromJSONTyped,
    RabbitmqSeedSpecToJSON,
    RabbitmqSeedSpecToJSONTyped,
} from './RabbitmqSeedSpec';
import type { SlotCredentials } from './SlotCredentials';
import {
    SlotCredentialsFromJSON,
    SlotCredentialsFromJSONTyped,
    SlotCredentialsToJSON,
    SlotCredentialsToJSONTyped,
} from './SlotCredentials';

export interface RabbitmqSlotSpec {

    callerApp: string;

    callerRun: string;

    category?: string;

    pool?: PoolSpec;

    precreateResource?: boolean;

    requestedCredentials?: SlotCredentials;

    seed?: RabbitmqSeedSpec;

    timeoutSeconds: number;

    version?: string;

    vhostName?: string;
}

export function instanceOfRabbitmqSlotSpec(value: object): value is RabbitmqSlotSpec {
    if (!('callerApp' in value) || value['callerApp'] === undefined) return false;
    if (!('callerRun' in value) || value['callerRun'] === undefined) return false;
    if (!('timeoutSeconds' in value) || value['timeoutSeconds'] === undefined) return false;
    return true;
}

export function RabbitmqSlotSpecFromJSON(json: any): RabbitmqSlotSpec {
    return RabbitmqSlotSpecFromJSONTyped(json, false);
}

export function RabbitmqSlotSpecFromJSONTyped(json: any, ignoreDiscriminator: boolean): RabbitmqSlotSpec {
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
        'seed': json['seed'] == null ? undefined : RabbitmqSeedSpecFromJSON(json['seed']),
        'timeoutSeconds': json['timeoutSeconds'],
        'version': json['version'] == null ? undefined : json['version'],
        'vhostName': json['vhostName'] == null ? undefined : json['vhostName'],
    };
}

export function RabbitmqSlotSpecToJSON(json: any): RabbitmqSlotSpec {
    return RabbitmqSlotSpecToJSONTyped(json, false);
}

export function RabbitmqSlotSpecToJSONTyped(value?: RabbitmqSlotSpec | null, ignoreDiscriminator: boolean = false): any {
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
        'seed': RabbitmqSeedSpecToJSON(value['seed']),
        'timeoutSeconds': value['timeoutSeconds'],
        'version': value['version'],
        'vhostName': value['vhostName'],
    };
}
