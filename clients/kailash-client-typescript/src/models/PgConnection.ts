/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface PgConnection {

    category?: string;

    database?: string;

    host?: string;

    parameters?: { [key: string]: string; };

    port?: number;

    scheme?: string;

    searchPath?: string;
}

export function instanceOfPgConnection(value: object): value is PgConnection {
    return true;
}

export function PgConnectionFromJSON(json: any): PgConnection {
    return PgConnectionFromJSONTyped(json, false);
}

export function PgConnectionFromJSONTyped(json: any, ignoreDiscriminator: boolean): PgConnection {
    if (json == null) {
        return json;
    }
    return {

        'category': json['category'] == null ? undefined : json['category'],
        'database': json['database'] == null ? undefined : json['database'],
        'host': json['host'] == null ? undefined : json['host'],
        'parameters': json['parameters'] == null ? undefined : json['parameters'],
        'port': json['port'] == null ? undefined : json['port'],
        'scheme': json['scheme'] == null ? undefined : json['scheme'],
        'searchPath': json['searchPath'] == null ? undefined : json['searchPath'],
    };
}

export function PgConnectionToJSON(json: any): PgConnection {
    return PgConnectionToJSONTyped(json, false);
}

export function PgConnectionToJSONTyped(value?: PgConnection | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'category': value['category'],
        'database': value['database'],
        'host': value['host'],
        'parameters': value['parameters'],
        'port': value['port'],
        'scheme': value['scheme'],
        'searchPath': value['searchPath'],
    };
}
