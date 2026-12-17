/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface LoginResult {

    expiresAt?: Date;

    token?: string;
}

export function instanceOfLoginResult(value: object): value is LoginResult {
    return true;
}

export function LoginResultFromJSON(json: any): LoginResult {
    return LoginResultFromJSONTyped(json, false);
}

export function LoginResultFromJSONTyped(json: any, ignoreDiscriminator: boolean): LoginResult {
    if (json == null) {
        return json;
    }
    return {

        'expiresAt': json['expiresAt'] == null ? undefined : (new Date(json['expiresAt'])),
        'token': json['token'] == null ? undefined : json['token'],
    };
}

export function LoginResultToJSON(json: any): LoginResult {
    return LoginResultToJSONTyped(json, false);
}

export function LoginResultToJSONTyped(value?: LoginResult | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'expiresAt': value['expiresAt'] == null ? value['expiresAt'] : value['expiresAt'].toISOString(),
        'token': value['token'],
    };
}
