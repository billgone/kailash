/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface EsTemplateDeclaration {

    body?: string;

    name?: string;
}

export function instanceOfEsTemplateDeclaration(value: object): value is EsTemplateDeclaration {
    return true;
}

export function EsTemplateDeclarationFromJSON(json: any): EsTemplateDeclaration {
    return EsTemplateDeclarationFromJSONTyped(json, false);
}

export function EsTemplateDeclarationFromJSONTyped(json: any, ignoreDiscriminator: boolean): EsTemplateDeclaration {
    if (json == null) {
        return json;
    }
    return {

        'body': json['body'] == null ? undefined : json['body'],
        'name': json['name'] == null ? undefined : json['name'],
    };
}

export function EsTemplateDeclarationToJSON(json: any): EsTemplateDeclaration {
    return EsTemplateDeclarationToJSONTyped(json, false);
}

export function EsTemplateDeclarationToJSONTyped(value?: EsTemplateDeclaration | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'body': value['body'],
        'name': value['name'],
    };
}
