/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface BindingDecl {

    arguments?: { [key: string]: object; };

    destination: string;

    routingKey?: string;

    source: string;
}

export function instanceOfBindingDecl(value: object): value is BindingDecl {
    if (!('destination' in value) || value['destination'] === undefined) return false;
    if (!('source' in value) || value['source'] === undefined) return false;
    return true;
}

export function BindingDeclFromJSON(json: any): BindingDecl {
    return BindingDeclFromJSONTyped(json, false);
}

export function BindingDeclFromJSONTyped(json: any, ignoreDiscriminator: boolean): BindingDecl {
    if (json == null) {
        return json;
    }
    return {

        'arguments': json['arguments'] == null ? undefined : json['arguments'],
        'destination': json['destination'],
        'routingKey': json['routingKey'] == null ? undefined : json['routingKey'],
        'source': json['source'],
    };
}

export function BindingDeclToJSON(json: any): BindingDecl {
    return BindingDeclToJSONTyped(json, false);
}

export function BindingDeclToJSONTyped(value?: BindingDecl | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'arguments': value['arguments'],
        'destination': value['destination'],
        'routingKey': value['routingKey'],
        'source': value['source'],
    };
}
