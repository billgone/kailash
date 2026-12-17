/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface GaugeFieldDoc {

    description?: string;

    name?: string;
}

export function instanceOfGaugeFieldDoc(value: object): value is GaugeFieldDoc {
    return true;
}

export function GaugeFieldDocFromJSON(json: any): GaugeFieldDoc {
    return GaugeFieldDocFromJSONTyped(json, false);
}

export function GaugeFieldDocFromJSONTyped(json: any, ignoreDiscriminator: boolean): GaugeFieldDoc {
    if (json == null) {
        return json;
    }
    return {

        'description': json['description'] == null ? undefined : json['description'],
        'name': json['name'] == null ? undefined : json['name'],
    };
}

export function GaugeFieldDocToJSON(json: any): GaugeFieldDoc {
    return GaugeFieldDocToJSONTyped(json, false);
}

export function GaugeFieldDocToJSONTyped(value?: GaugeFieldDoc | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'description': value['description'],
        'name': value['name'],
    };
}
