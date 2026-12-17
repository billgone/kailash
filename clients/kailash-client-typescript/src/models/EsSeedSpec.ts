/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface EsSeedSpec {

    category?: string;

    seedDocs?: Array<{ [key: string]: object; }>;
}

export function instanceOfEsSeedSpec(value: object): value is EsSeedSpec {
    return true;
}

export function EsSeedSpecFromJSON(json: any): EsSeedSpec {
    return EsSeedSpecFromJSONTyped(json, false);
}

export function EsSeedSpecFromJSONTyped(json: any, ignoreDiscriminator: boolean): EsSeedSpec {
    if (json == null) {
        return json;
    }
    return {

        'category': json['category'] == null ? undefined : json['category'],
        'seedDocs': json['seedDocs'] == null ? undefined : json['seedDocs'],
    };
}

export function EsSeedSpecToJSON(json: any): EsSeedSpec {
    return EsSeedSpecToJSONTyped(json, false);
}

export function EsSeedSpecToJSONTyped(value?: EsSeedSpec | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'category': value['category'],
        'seedDocs': value['seedDocs'],
    };
}
