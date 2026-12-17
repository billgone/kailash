/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface ChromeConnection {

    category?: string;

    host?: string;

    path?: string;

    port?: number;

    scheme?: string;
}

export function instanceOfChromeConnection(value: object): value is ChromeConnection {
    return true;
}

export function ChromeConnectionFromJSON(json: any): ChromeConnection {
    return ChromeConnectionFromJSONTyped(json, false);
}

export function ChromeConnectionFromJSONTyped(json: any, ignoreDiscriminator: boolean): ChromeConnection {
    if (json == null) {
        return json;
    }
    return {

        'category': json['category'] == null ? undefined : json['category'],
        'host': json['host'] == null ? undefined : json['host'],
        'path': json['path'] == null ? undefined : json['path'],
        'port': json['port'] == null ? undefined : json['port'],
        'scheme': json['scheme'] == null ? undefined : json['scheme'],
    };
}

export function ChromeConnectionToJSON(json: any): ChromeConnection {
    return ChromeConnectionToJSONTyped(json, false);
}

export function ChromeConnectionToJSONTyped(value?: ChromeConnection | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'category': value['category'],
        'host': value['host'],
        'path': value['path'],
        'port': value['port'],
        'scheme': value['scheme'],
    };
}
