/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface DemoSeedSpec {

    category?: string;

    entries?: Array<string>;
}

export function instanceOfDemoSeedSpec(value: object): value is DemoSeedSpec {
    return true;
}

export function DemoSeedSpecFromJSON(json: any): DemoSeedSpec {
    return DemoSeedSpecFromJSONTyped(json, false);
}

export function DemoSeedSpecFromJSONTyped(json: any, ignoreDiscriminator: boolean): DemoSeedSpec {
    if (json == null) {
        return json;
    }
    return {

        'category': json['category'] == null ? undefined : json['category'],
        'entries': json['entries'] == null ? undefined : json['entries'],
    };
}

export function DemoSeedSpecToJSON(json: any): DemoSeedSpec {
    return DemoSeedSpecToJSONTyped(json, false);
}

export function DemoSeedSpecToJSONTyped(value?: DemoSeedSpec | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'category': value['category'],
        'entries': value['entries'],
    };
}
