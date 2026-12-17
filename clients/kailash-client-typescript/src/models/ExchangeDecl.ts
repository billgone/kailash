/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface ExchangeDecl {

    arguments?: { [key: string]: object; };

    durable?: boolean;

    name: string;

    type: string;
}

export function instanceOfExchangeDecl(value: object): value is ExchangeDecl {
    if (!('name' in value) || value['name'] === undefined) return false;
    if (!('type' in value) || value['type'] === undefined) return false;
    return true;
}

export function ExchangeDeclFromJSON(json: any): ExchangeDecl {
    return ExchangeDeclFromJSONTyped(json, false);
}

export function ExchangeDeclFromJSONTyped(json: any, ignoreDiscriminator: boolean): ExchangeDecl {
    if (json == null) {
        return json;
    }
    return {

        'arguments': json['arguments'] == null ? undefined : json['arguments'],
        'durable': json['durable'] == null ? undefined : json['durable'],
        'name': json['name'],
        'type': json['type'],
    };
}

export function ExchangeDeclToJSON(json: any): ExchangeDecl {
    return ExchangeDeclToJSONTyped(json, false);
}

export function ExchangeDeclToJSONTyped(value?: ExchangeDecl | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'arguments': value['arguments'],
        'durable': value['durable'],
        'name': value['name'],
        'type': value['type'],
    };
}
