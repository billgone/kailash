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

export interface RedisPinnedSeedSpec {

    category?: string;

    entries?: Array<SeedEntry>;
}

export function instanceOfRedisPinnedSeedSpec(value: object): value is RedisPinnedSeedSpec {
    return true;
}

export function RedisPinnedSeedSpecFromJSON(json: any): RedisPinnedSeedSpec {
    return RedisPinnedSeedSpecFromJSONTyped(json, false);
}

export function RedisPinnedSeedSpecFromJSONTyped(json: any, ignoreDiscriminator: boolean): RedisPinnedSeedSpec {
    if (json == null) {
        return json;
    }
    return {

        'category': json['category'] == null ? undefined : json['category'],
        'entries': json['entries'] == null ? undefined : ((json['entries'] as Array<any>).map(SeedEntryFromJSON)),
    };
}

export function RedisPinnedSeedSpecToJSON(json: any): RedisPinnedSeedSpec {
    return RedisPinnedSeedSpecToJSONTyped(json, false);
}

export function RedisPinnedSeedSpecToJSONTyped(value?: RedisPinnedSeedSpec | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'category': value['category'],
        'entries': value['entries'] == null ? undefined : ((value['entries'] as Array<any>).map(SeedEntryToJSON)),
    };
}
