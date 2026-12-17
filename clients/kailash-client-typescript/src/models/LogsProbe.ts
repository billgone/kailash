/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface LogsProbe {

    entries?: Array<{ [key: string]: any; }>;

    page?: number;

    size?: number;

    slotId?: string;

    total?: number;
}

export function instanceOfLogsProbe(value: object): value is LogsProbe {
    return true;
}

export function LogsProbeFromJSON(json: any): LogsProbe {
    return LogsProbeFromJSONTyped(json, false);
}

export function LogsProbeFromJSONTyped(json: any, ignoreDiscriminator: boolean): LogsProbe {
    if (json == null) {
        return json;
    }
    return {

        'entries': json['entries'] == null ? undefined : json['entries'],
        'page': json['page'] == null ? undefined : json['page'],
        'size': json['size'] == null ? undefined : json['size'],
        'slotId': json['slotId'] == null ? undefined : json['slotId'],
        'total': json['total'] == null ? undefined : json['total'],
    };
}

export function LogsProbeToJSON(json: any): LogsProbe {
    return LogsProbeToJSONTyped(json, false);
}

export function LogsProbeToJSONTyped(value?: LogsProbe | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'entries': value['entries'],
        'page': value['page'],
        'size': value['size'],
        'slotId': value['slotId'],
        'total': value['total'],
    };
}
