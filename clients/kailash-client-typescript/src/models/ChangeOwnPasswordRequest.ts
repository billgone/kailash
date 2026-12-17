/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface ChangeOwnPasswordRequest {

    newPassword: string;

    oldPassword: string;
}

export function instanceOfChangeOwnPasswordRequest(value: object): value is ChangeOwnPasswordRequest {
    if (!('newPassword' in value) || value['newPassword'] === undefined) return false;
    if (!('oldPassword' in value) || value['oldPassword'] === undefined) return false;
    return true;
}

export function ChangeOwnPasswordRequestFromJSON(json: any): ChangeOwnPasswordRequest {
    return ChangeOwnPasswordRequestFromJSONTyped(json, false);
}

export function ChangeOwnPasswordRequestFromJSONTyped(json: any, ignoreDiscriminator: boolean): ChangeOwnPasswordRequest {
    if (json == null) {
        return json;
    }
    return {

        'newPassword': json['newPassword'],
        'oldPassword': json['oldPassword'],
    };
}

export function ChangeOwnPasswordRequestToJSON(json: any): ChangeOwnPasswordRequest {
    return ChangeOwnPasswordRequestToJSONTyped(json, false);
}

export function ChangeOwnPasswordRequestToJSONTyped(value?: ChangeOwnPasswordRequest | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'newPassword': value['newPassword'],
        'oldPassword': value['oldPassword'],
    };
}
