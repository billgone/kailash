/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface PoolSpec {

    empty?: boolean;

    initialized?: boolean;
}

export function instanceOfPoolSpec(value: object): value is PoolSpec {
    return true;
}

export function PoolSpecFromJSON(json: any): PoolSpec {
    return PoolSpecFromJSONTyped(json, false);
}

export function PoolSpecFromJSONTyped(json: any, ignoreDiscriminator: boolean): PoolSpec {
    if (json == null) {
        return json;
    }
    return {

        'empty': json['empty'] == null ? undefined : json['empty'],
        'initialized': json['initialized'] == null ? undefined : json['initialized'],
    };
}

export function PoolSpecToJSON(json: any): PoolSpec {
    return PoolSpecToJSONTyped(json, false);
}

export function PoolSpecToJSONTyped(value?: PoolSpec | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'empty': value['empty'],
        'initialized': value['initialized'],
    };
}
