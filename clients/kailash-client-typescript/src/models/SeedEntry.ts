/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface SeedEntry {

    key?: string;

    ttlSeconds?: number;

    value?: string;
}

export function instanceOfSeedEntry(value: object): value is SeedEntry {
    return true;
}

export function SeedEntryFromJSON(json: any): SeedEntry {
    return SeedEntryFromJSONTyped(json, false);
}

export function SeedEntryFromJSONTyped(json: any, ignoreDiscriminator: boolean): SeedEntry {
    if (json == null) {
        return json;
    }
    return {

        'key': json['key'] == null ? undefined : json['key'],
        'ttlSeconds': json['ttlSeconds'] == null ? undefined : json['ttlSeconds'],
        'value': json['value'] == null ? undefined : json['value'],
    };
}

export function SeedEntryToJSON(json: any): SeedEntry {
    return SeedEntryToJSONTyped(json, false);
}

export function SeedEntryToJSONTyped(value?: SeedEntry | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'key': value['key'],
        'ttlSeconds': value['ttlSeconds'],
        'value': value['value'],
    };
}
