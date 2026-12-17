/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface MinioConnection {

    category?: string;

    host?: string;

    port?: number;

    scheme?: string;
}

export function instanceOfMinioConnection(value: object): value is MinioConnection {
    return true;
}

export function MinioConnectionFromJSON(json: any): MinioConnection {
    return MinioConnectionFromJSONTyped(json, false);
}

export function MinioConnectionFromJSONTyped(json: any, ignoreDiscriminator: boolean): MinioConnection {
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

export function MinioConnectionToJSON(json: any): MinioConnection {
    return MinioConnectionToJSONTyped(json, false);
}

export function MinioConnectionToJSONTyped(value?: MinioConnection | null, ignoreDiscriminator: boolean = false): any {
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
