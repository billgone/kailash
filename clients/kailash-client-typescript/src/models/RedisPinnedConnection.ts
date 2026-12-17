/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface RedisPinnedConnection {

    category?: string;

    db?: number;

    host?: string;

    port?: number;

    scheme?: string;
}

export function instanceOfRedisPinnedConnection(value: object): value is RedisPinnedConnection {
    return true;
}

export function RedisPinnedConnectionFromJSON(json: any): RedisPinnedConnection {
    return RedisPinnedConnectionFromJSONTyped(json, false);
}

export function RedisPinnedConnectionFromJSONTyped(json: any, ignoreDiscriminator: boolean): RedisPinnedConnection {
    if (json == null) {
        return json;
    }
    return {

        'category': json['category'] == null ? undefined : json['category'],
        'db': json['db'] == null ? undefined : json['db'],
        'host': json['host'] == null ? undefined : json['host'],
        'port': json['port'] == null ? undefined : json['port'],
        'scheme': json['scheme'] == null ? undefined : json['scheme'],
    };
}

export function RedisPinnedConnectionToJSON(json: any): RedisPinnedConnection {
    return RedisPinnedConnectionToJSONTyped(json, false);
}

export function RedisPinnedConnectionToJSONTyped(value?: RedisPinnedConnection | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'category': value['category'],
        'db': value['db'],
        'host': value['host'],
        'port': value['port'],
        'scheme': value['scheme'],
    };
}
