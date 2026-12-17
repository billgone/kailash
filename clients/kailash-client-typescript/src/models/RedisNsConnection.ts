/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface RedisNsConnection {

    category?: string;

    host?: string;

    port?: number;

    scheme?: string;
}

export function instanceOfRedisNsConnection(value: object): value is RedisNsConnection {
    return true;
}

export function RedisNsConnectionFromJSON(json: any): RedisNsConnection {
    return RedisNsConnectionFromJSONTyped(json, false);
}

export function RedisNsConnectionFromJSONTyped(json: any, ignoreDiscriminator: boolean): RedisNsConnection {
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

export function RedisNsConnectionToJSON(json: any): RedisNsConnection {
    return RedisNsConnectionToJSONTyped(json, false);
}

export function RedisNsConnectionToJSONTyped(value?: RedisNsConnection | null, ignoreDiscriminator: boolean = false): any {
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
