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
import type { DemoSeedSpec } from './DemoSeedSpec';
import {
    DemoSeedSpecFromJSON,
    DemoSeedSpecFromJSONTyped,
    DemoSeedSpecToJSON,
    DemoSeedSpecToJSONTyped,
} from './DemoSeedSpec';

export interface DemoSlotSpec {

    callerApp: string;

    callerRun: string;

    category?: string;

    label?: string;

    pool?: PoolSpec;

    precreateResource?: boolean;

    requestedCredentials?: SlotCredentials;

    seed?: DemoSeedSpec;

    timeoutSeconds: number;

    version?: string;
}

export function instanceOfDemoSlotSpec(value: object): value is DemoSlotSpec {
    if (!('callerApp' in value) || value['callerApp'] === undefined) return false;
    if (!('callerRun' in value) || value['callerRun'] === undefined) return false;
    if (!('timeoutSeconds' in value) || value['timeoutSeconds'] === undefined) return false;
    return true;
}

export function DemoSlotSpecFromJSON(json: any): DemoSlotSpec {
    return DemoSlotSpecFromJSONTyped(json, false);
}

export function DemoSlotSpecFromJSONTyped(json: any, ignoreDiscriminator: boolean): DemoSlotSpec {
    if (json == null) {
        return json;
    }
    return {

        'callerApp': json['callerApp'],
        'callerRun': json['callerRun'],
        'category': json['category'] == null ? undefined : json['category'],
        'label': json['label'] == null ? undefined : json['label'],
        'pool': json['pool'] == null ? undefined : PoolSpecFromJSON(json['pool']),
        'precreateResource': json['precreateResource'] == null ? undefined : json['precreateResource'],
        'requestedCredentials': json['requestedCredentials'] == null ? undefined : SlotCredentialsFromJSON(json['requestedCredentials']),
        'seed': json['seed'] == null ? undefined : DemoSeedSpecFromJSON(json['seed']),
        'timeoutSeconds': json['timeoutSeconds'],
        'version': json['version'] == null ? undefined : json['version'],
    };
}

export function DemoSlotSpecToJSON(json: any): DemoSlotSpec {
    return DemoSlotSpecToJSONTyped(json, false);
}

export function DemoSlotSpecToJSONTyped(value?: DemoSlotSpec | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'callerApp': value['callerApp'],
        'callerRun': value['callerRun'],
        'category': value['category'],
        'label': value['label'],
        'pool': PoolSpecToJSON(value['pool']),
        'precreateResource': value['precreateResource'],
        'requestedCredentials': SlotCredentialsToJSON(value['requestedCredentials']),
        'seed': DemoSeedSpecToJSON(value['seed']),
        'timeoutSeconds': value['timeoutSeconds'],
        'version': value['version'],
    };
}
