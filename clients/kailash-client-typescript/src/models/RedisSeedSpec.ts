/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';
import type { SeedEntry } from './SeedEntry';
import {
    SeedEntryFromJSON,
    SeedEntryFromJSONTyped,
    SeedEntryToJSON,
    SeedEntryToJSONTyped,
} from './SeedEntry';

export interface RedisSeedSpec {

    category?: string;

    entries?: Array<SeedEntry>;
}

export function instanceOfRedisSeedSpec(value: object): value is RedisSeedSpec {
    return true;
}

export function RedisSeedSpecFromJSON(json: any): RedisSeedSpec {
    return RedisSeedSpecFromJSONTyped(json, false);
}

export function RedisSeedSpecFromJSONTyped(json: any, ignoreDiscriminator: boolean): RedisSeedSpec {
    if (json == null) {
        return json;
    }
    return {

        'category': json['category'] == null ? undefined : json['category'],
        'entries': json['entries'] == null ? undefined : ((json['entries'] as Array<any>).map(SeedEntryFromJSON)),
    };
}

export function RedisSeedSpecToJSON(json: any): RedisSeedSpec {
    return RedisSeedSpecToJSONTyped(json, false);
}

export function RedisSeedSpecToJSONTyped(value?: RedisSeedSpec | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'category': value['category'],
        'entries': value['entries'] == null ? undefined : ((value['entries'] as Array<any>).map(SeedEntryToJSON)),
    };
}
