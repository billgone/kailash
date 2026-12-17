/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface DemoConnection {

    category?: string;

    host?: string;

    port?: number;

    scheme?: string;
}

export function instanceOfDemoConnection(value: object): value is DemoConnection {
    return true;
}

export function DemoConnectionFromJSON(json: any): DemoConnection {
    return DemoConnectionFromJSONTyped(json, false);
}

export function DemoConnectionFromJSONTyped(json: any, ignoreDiscriminator: boolean): DemoConnection {
    if (json == null) {
        return json;
    }
    return {

        'category': json['category'] == null ? undefined : json['category'],
        'host': json['host'] == null ? undefined : json['host'],
        'port': json['port'] == null ? undefined : json['port'],
        'scheme': json['scheme'] == null ? undefined : json['scheme'],
    };
}

export function DemoConnectionToJSON(json: any): DemoConnection {
    return DemoConnectionToJSONTyped(json, false);
}

export function DemoConnectionToJSONTyped(value?: DemoConnection | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'category': value['category'],
        'host': value['host'],
        'port': value['port'],
        'scheme': value['scheme'],
    };
}
