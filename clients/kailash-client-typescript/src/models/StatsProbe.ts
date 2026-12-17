/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface StatsProbe {

    docCount?: number;

    extra?: { [key: string]: any; };

    sizeBytes?: string;

    slotId?: string;
}

export function instanceOfStatsProbe(value: object): value is StatsProbe {
    return true;
}

export function StatsProbeFromJSON(json: any): StatsProbe {
    return StatsProbeFromJSONTyped(json, false);
}

export function StatsProbeFromJSONTyped(json: any, ignoreDiscriminator: boolean): StatsProbe {
    if (json == null) {
        return json;
    }
    return {

        'docCount': json['docCount'] == null ? undefined : json['docCount'],
        'extra': json['extra'] == null ? undefined : json['extra'],
        'sizeBytes': json['sizeBytes'] == null ? undefined : json['sizeBytes'],
        'slotId': json['slotId'] == null ? undefined : json['slotId'],
    };
}

export function StatsProbeToJSON(json: any): StatsProbe {
    return StatsProbeToJSONTyped(json, false);
}

export function StatsProbeToJSONTyped(value?: StatsProbe | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'docCount': value['docCount'],
        'extra': value['extra'],
        'sizeBytes': value['sizeBytes'],
        'slotId': value['slotId'],
    };
}
