/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface MysqlConnection {

    category?: string;

    database?: string;

    host?: string;

    port?: number;

    scheme?: string;
}

export function instanceOfMysqlConnection(value: object): value is MysqlConnection {
    return true;
}

export function MysqlConnectionFromJSON(json: any): MysqlConnection {
    return MysqlConnectionFromJSONTyped(json, false);
}

export function MysqlConnectionFromJSONTyped(json: any, ignoreDiscriminator: boolean): MysqlConnection {
    if (json == null) {
        return json;
    }
    return {

        'category': json['category'] == null ? undefined : json['category'],
        'database': json['database'] == null ? undefined : json['database'],
        'host': json['host'] == null ? undefined : json['host'],
        'port': json['port'] == null ? undefined : json['port'],
        'scheme': json['scheme'] == null ? undefined : json['scheme'],
    };
}

export function MysqlConnectionToJSON(json: any): MysqlConnection {
    return MysqlConnectionToJSONTyped(json, false);
}

export function MysqlConnectionToJSONTyped(value?: MysqlConnection | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'category': value['category'],
        'database': value['database'],
        'host': value['host'],
        'port': value['port'],
        'scheme': value['scheme'],
    };
}
