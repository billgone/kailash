/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';
import type { Entry } from './Entry';
import {
    EntryFromJSON,
    EntryFromJSONTyped,
    EntryToJSON,
    EntryToJSONTyped,
} from './Entry';

export interface MinioSeedSpec {

    category?: string;

    entries?: Array<Entry>;
}

export function instanceOfMinioSeedSpec(value: object): value is MinioSeedSpec {
    return true;
}

export function MinioSeedSpecFromJSON(json: any): MinioSeedSpec {
    return MinioSeedSpecFromJSONTyped(json, false);
}

export function MinioSeedSpecFromJSONTyped(json: any, ignoreDiscriminator: boolean): MinioSeedSpec {
    if (json == null) {
        return json;
    }
    return {

        'category': json['category'] == null ? undefined : json['category'],
        'entries': json['entries'] == null ? undefined : ((json['entries'] as Array<any>).map(EntryFromJSON)),
    };
}

export function MinioSeedSpecToJSON(json: any): MinioSeedSpec {
    return MinioSeedSpecToJSONTyped(json, false);
}

export function MinioSeedSpecToJSONTyped(value?: MinioSeedSpec | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'category': value['category'],
        'entries': value['entries'] == null ? undefined : ((value['entries'] as Array<any>).map(EntryToJSON)),
    };
}
