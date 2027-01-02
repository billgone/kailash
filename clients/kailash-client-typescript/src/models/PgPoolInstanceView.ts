/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface PgPoolInstanceView {

    capacity?: number;

    instanceName?: string;

    lastError?: string;

    oldestWaitSeconds?: number;

    poolCapacity?: number;

    stateCounts?: { [key: string]: number; };
}

export function instanceOfPgPoolInstanceView(value: object): value is PgPoolInstanceView {
    return true;
}

export function PgPoolInstanceViewFromJSON(json: any): PgPoolInstanceView {
    return PgPoolInstanceViewFromJSONTyped(json, false);
}

export function PgPoolInstanceViewFromJSONTyped(json: any, ignoreDiscriminator: boolean): PgPoolInstanceView {
    if (json == null) {
        return json;
    }
    return {

        'capacity': json['capacity'] == null ? undefined : json['capacity'],
        'instanceName': json['instanceName'] == null ? undefined : json['instanceName'],
        'lastError': json['lastError'] == null ? undefined : json['lastError'],
        'oldestWaitSeconds': json['oldestWaitSeconds'] == null ? undefined : json['oldestWaitSeconds'],
        'poolCapacity': json['poolCapacity'] == null ? undefined : json['poolCapacity'],
        'stateCounts': json['stateCounts'] == null ? undefined : json['stateCounts'],
    };
}

export function PgPoolInstanceViewToJSON(json: any): PgPoolInstanceView {
    return PgPoolInstanceViewToJSONTyped(json, false);
}

export function PgPoolInstanceViewToJSONTyped(value?: PgPoolInstanceView | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'capacity': value['capacity'],
        'instanceName': value['instanceName'],
        'lastError': value['lastError'],
        'oldestWaitSeconds': value['oldestWaitSeconds'],
        'poolCapacity': value['poolCapacity'],
        'stateCounts': value['stateCounts'],
    };
}
