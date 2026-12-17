/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface QueueDecl {

    arguments?: { [key: string]: object; };

    autoDelete?: boolean;

    durable?: boolean;

    exclusive?: boolean;

    name: string;
}

export function instanceOfQueueDecl(value: object): value is QueueDecl {
    if (!('name' in value) || value['name'] === undefined) return false;
    return true;
}

export function QueueDeclFromJSON(json: any): QueueDecl {
    return QueueDeclFromJSONTyped(json, false);
}

export function QueueDeclFromJSONTyped(json: any, ignoreDiscriminator: boolean): QueueDecl {
    if (json == null) {
        return json;
    }
    return {

        'arguments': json['arguments'] == null ? undefined : json['arguments'],
        'autoDelete': json['autoDelete'] == null ? undefined : json['autoDelete'],
        'durable': json['durable'] == null ? undefined : json['durable'],
        'exclusive': json['exclusive'] == null ? undefined : json['exclusive'],
        'name': json['name'],
    };
}

export function QueueDeclToJSON(json: any): QueueDecl {
    return QueueDeclToJSONTyped(json, false);
}

export function QueueDeclToJSONTyped(value?: QueueDecl | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'arguments': value['arguments'],
        'autoDelete': value['autoDelete'],
        'durable': value['durable'],
        'exclusive': value['exclusive'],
        'name': value['name'],
    };
}
