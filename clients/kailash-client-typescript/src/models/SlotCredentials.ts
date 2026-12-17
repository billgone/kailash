/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface SlotCredentials {

    password?: string;

    token?: string;

    username?: string;
}

export function instanceOfSlotCredentials(value: object): value is SlotCredentials {
    return true;
}

export function SlotCredentialsFromJSON(json: any): SlotCredentials {
    return SlotCredentialsFromJSONTyped(json, false);
}

export function SlotCredentialsFromJSONTyped(json: any, ignoreDiscriminator: boolean): SlotCredentials {
    if (json == null) {
        return json;
    }
    return {

        'password': json['password'] == null ? undefined : json['password'],
        'token': json['token'] == null ? undefined : json['token'],
        'username': json['username'] == null ? undefined : json['username'],
    };
}

export function SlotCredentialsToJSON(json: any): SlotCredentials {
    return SlotCredentialsToJSONTyped(json, false);
}

export function SlotCredentialsToJSONTyped(value?: SlotCredentials | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'password': value['password'],
        'token': value['token'],
        'username': value['username'],
    };
}
