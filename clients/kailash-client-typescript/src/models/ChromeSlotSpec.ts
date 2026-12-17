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

export interface ChromeSlotSpec {

    callerApp: string;

    callerRun: string;

    category?: string;

    precreateResource?: boolean;

    proxyPort?: number;

    requestedCredentials?: SlotCredentials;

    timeoutSeconds: number;

    version?: string;
}

export function instanceOfChromeSlotSpec(value: object): value is ChromeSlotSpec {
    if (!('callerApp' in value) || value['callerApp'] === undefined) return false;
    if (!('callerRun' in value) || value['callerRun'] === undefined) return false;
    if (!('timeoutSeconds' in value) || value['timeoutSeconds'] === undefined) return false;
    return true;
}

export function ChromeSlotSpecFromJSON(json: any): ChromeSlotSpec {
    return ChromeSlotSpecFromJSONTyped(json, false);
}

export function ChromeSlotSpecFromJSONTyped(json: any, ignoreDiscriminator: boolean): ChromeSlotSpec {
    if (json == null) {
        return json;
    }
    return {

        'callerApp': json['callerApp'],
        'callerRun': json['callerRun'],
        'category': json['category'] == null ? undefined : json['category'],
        'precreateResource': json['precreateResource'] == null ? undefined : json['precreateResource'],
        'proxyPort': json['proxyPort'] == null ? undefined : json['proxyPort'],
        'requestedCredentials': json['requestedCredentials'] == null ? undefined : SlotCredentialsFromJSON(json['requestedCredentials']),
        'timeoutSeconds': json['timeoutSeconds'],
        'version': json['version'] == null ? undefined : json['version'],
    };
}

export function ChromeSlotSpecToJSON(json: any): ChromeSlotSpec {
    return ChromeSlotSpecToJSONTyped(json, false);
}

export function ChromeSlotSpecToJSONTyped(value?: ChromeSlotSpec | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'callerApp': value['callerApp'],
        'callerRun': value['callerRun'],
        'category': value['category'],
        'precreateResource': value['precreateResource'],
        'proxyPort': value['proxyPort'],
        'requestedCredentials': SlotCredentialsToJSON(value['requestedCredentials']),
        'timeoutSeconds': value['timeoutSeconds'],
        'version': value['version'],
    };
}
