/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface HatchetConnection {

    category?: string;

    host?: string;

    managementUrl?: string;

    port?: number;

    scheme?: string;
}

export function instanceOfHatchetConnection(value: object): value is HatchetConnection {
    return true;
}

export function HatchetConnectionFromJSON(json: any): HatchetConnection {
    return HatchetConnectionFromJSONTyped(json, false);
}

export function HatchetConnectionFromJSONTyped(json: any, ignoreDiscriminator: boolean): HatchetConnection {
    if (json == null) {
        return json;
    }
    return {

        'category': json['category'] == null ? undefined : json['category'],
        'host': json['host'] == null ? undefined : json['host'],
        'managementUrl': json['managementUrl'] == null ? undefined : json['managementUrl'],
        'port': json['port'] == null ? undefined : json['port'],
        'scheme': json['scheme'] == null ? undefined : json['scheme'],
    };
}

export function HatchetConnectionToJSON(json: any): HatchetConnection {
    return HatchetConnectionToJSONTyped(json, false);
}

export function HatchetConnectionToJSONTyped(value?: HatchetConnection | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'category': value['category'],
        'host': value['host'],
        'managementUrl': value['managementUrl'],
        'port': value['port'],
        'scheme': value['scheme'],
    };
}
