/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface EsConnection {

    category?: string;

    host?: string;

    port?: number;

    scheme?: string;
}

export function instanceOfEsConnection(value: object): value is EsConnection {
    return true;
}

export function EsConnectionFromJSON(json: any): EsConnection {
    return EsConnectionFromJSONTyped(json, false);
}

export function EsConnectionFromJSONTyped(json: any, ignoreDiscriminator: boolean): EsConnection {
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

export function EsConnectionToJSON(json: any): EsConnection {
    return EsConnectionToJSONTyped(json, false);
}

export function EsConnectionToJSONTyped(value?: EsConnection | null, ignoreDiscriminator: boolean = false): any {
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
