/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface RabbitmqConnection {

    category?: string;

    host?: string;

    managementUrl?: string;

    port?: number;

    scheme?: string;

    vhost?: string;
}

export function instanceOfRabbitmqConnection(value: object): value is RabbitmqConnection {
    return true;
}

export function RabbitmqConnectionFromJSON(json: any): RabbitmqConnection {
    return RabbitmqConnectionFromJSONTyped(json, false);
}

export function RabbitmqConnectionFromJSONTyped(json: any, ignoreDiscriminator: boolean): RabbitmqConnection {
    if (json == null) {
        return json;
    }
    return {

        'category': json['category'] == null ? undefined : json['category'],
        'host': json['host'] == null ? undefined : json['host'],
        'managementUrl': json['managementUrl'] == null ? undefined : json['managementUrl'],
        'port': json['port'] == null ? undefined : json['port'],
        'scheme': json['scheme'] == null ? undefined : json['scheme'],
        'vhost': json['vhost'] == null ? undefined : json['vhost'],
    };
}

export function RabbitmqConnectionToJSON(json: any): RabbitmqConnection {
    return RabbitmqConnectionToJSONTyped(json, false);
}

export function RabbitmqConnectionToJSONTyped(value?: RabbitmqConnection | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'category': value['category'],
        'host': value['host'],
        'managementUrl': value['managementUrl'],
        'port': value['port'],
        'scheme': value['scheme'],
        'vhost': value['vhost'],
    };
}
