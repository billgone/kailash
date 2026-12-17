/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface SpecFieldDoc {

    description?: string;

    jsonType?: string;

    name?: string;

    required?: boolean;
}

export function instanceOfSpecFieldDoc(value: object): value is SpecFieldDoc {
    return true;
}

export function SpecFieldDocFromJSON(json: any): SpecFieldDoc {
    return SpecFieldDocFromJSONTyped(json, false);
}

export function SpecFieldDocFromJSONTyped(json: any, ignoreDiscriminator: boolean): SpecFieldDoc {
    if (json == null) {
        return json;
    }
    return {

        'description': json['description'] == null ? undefined : json['description'],
        'jsonType': json['jsonType'] == null ? undefined : json['jsonType'],
        'name': json['name'] == null ? undefined : json['name'],
        'required': json['required'] == null ? undefined : json['required'],
    };
}

export function SpecFieldDocToJSON(json: any): SpecFieldDoc {
    return SpecFieldDocToJSONTyped(json, false);
}

export function SpecFieldDocToJSONTyped(value?: SpecFieldDoc | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'description': value['description'],
        'jsonType': value['jsonType'],
        'name': value['name'],
        'required': value['required'],
    };
}
