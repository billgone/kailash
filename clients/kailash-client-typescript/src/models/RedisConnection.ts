/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface RedisConnection {

    category?: string;

    channelPrefix?: string;

    db?: number;

    host?: string;

    port?: number;

    scheme?: string;
}

export function instanceOfRedisConnection(value: object): value is RedisConnection {
    return true;
}

export function RedisConnectionFromJSON(json: any): RedisConnection {
    return RedisConnectionFromJSONTyped(json, false);
}

export function RedisConnectionFromJSONTyped(json: any, ignoreDiscriminator: boolean): RedisConnection {
    if (json == null) {
        return json;
    }
    return {

        'category': json['category'] == null ? undefined : json['category'],
        'channelPrefix': json['channelPrefix'] == null ? undefined : json['channelPrefix'],
        'db': json['db'] == null ? undefined : json['db'],
        'host': json['host'] == null ? undefined : json['host'],
        'port': json['port'] == null ? undefined : json['port'],
        'scheme': json['scheme'] == null ? undefined : json['scheme'],
    };
}

export function RedisConnectionToJSON(json: any): RedisConnection {
    return RedisConnectionToJSONTyped(json, false);
}

export function RedisConnectionToJSONTyped(value?: RedisConnection | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'category': value['category'],
        'channelPrefix': value['channelPrefix'],
        'db': value['db'],
        'host': value['host'],
        'port': value['port'],
        'scheme': value['scheme'],
    };
}
