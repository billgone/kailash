/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface Entry {

    content?: string;

    contentType?: string;

    objectKey?: string;
}

export function instanceOfEntry(value: object): value is Entry {
    return true;
}

export function EntryFromJSON(json: any): Entry {
    return EntryFromJSONTyped(json, false);
}

export function EntryFromJSONTyped(json: any, ignoreDiscriminator: boolean): Entry {
    if (json == null) {
        return json;
    }
    return {

        'content': json['content'] == null ? undefined : json['content'],
        'contentType': json['contentType'] == null ? undefined : json['contentType'],
        'objectKey': json['objectKey'] == null ? undefined : json['objectKey'],
    };
}

export function EntryToJSON(json: any): Entry {
    return EntryToJSONTyped(json, false);
}

export function EntryToJSONTyped(value?: Entry | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'content': value['content'],
        'contentType': value['contentType'],
        'objectKey': value['objectKey'],
    };
}
