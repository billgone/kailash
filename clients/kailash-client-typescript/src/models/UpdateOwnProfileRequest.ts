/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface UpdateOwnProfileRequest {

    nickName?: string;

    username?: string;
}

export function instanceOfUpdateOwnProfileRequest(value: object): value is UpdateOwnProfileRequest {
    return true;
}

export function UpdateOwnProfileRequestFromJSON(json: any): UpdateOwnProfileRequest {
    return UpdateOwnProfileRequestFromJSONTyped(json, false);
}

export function UpdateOwnProfileRequestFromJSONTyped(json: any, ignoreDiscriminator: boolean): UpdateOwnProfileRequest {
    if (json == null) {
        return json;
    }
    return {

        'nickName': json['nickName'] == null ? undefined : json['nickName'],
        'username': json['username'] == null ? undefined : json['username'],
    };
}

export function UpdateOwnProfileRequestToJSON(json: any): UpdateOwnProfileRequest {
    return UpdateOwnProfileRequestToJSONTyped(json, false);
}

export function UpdateOwnProfileRequestToJSONTyped(value?: UpdateOwnProfileRequest | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'nickName': value['nickName'],
        'username': value['username'],
    };
}
