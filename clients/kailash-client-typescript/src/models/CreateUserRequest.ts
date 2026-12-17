/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface CreateUserRequest {

    agentPool?: string;

    nickName: string;

    password: string;

    role: string;

    tenantId?: string;

    username: string;
}

export function instanceOfCreateUserRequest(value: object): value is CreateUserRequest {
    if (!('nickName' in value) || value['nickName'] === undefined) return false;
    if (!('password' in value) || value['password'] === undefined) return false;
    if (!('role' in value) || value['role'] === undefined) return false;
    if (!('username' in value) || value['username'] === undefined) return false;
    return true;
}

export function CreateUserRequestFromJSON(json: any): CreateUserRequest {
    return CreateUserRequestFromJSONTyped(json, false);
}

export function CreateUserRequestFromJSONTyped(json: any, ignoreDiscriminator: boolean): CreateUserRequest {
    if (json == null) {
        return json;
    }
    return {

        'agentPool': json['agentPool'] == null ? undefined : json['agentPool'],
        'nickName': json['nickName'],
        'password': json['password'],
        'role': json['role'],
        'tenantId': json['tenantId'] == null ? undefined : json['tenantId'],
        'username': json['username'],
    };
}

export function CreateUserRequestToJSON(json: any): CreateUserRequest {
    return CreateUserRequestToJSONTyped(json, false);
}

export function CreateUserRequestToJSONTyped(value?: CreateUserRequest | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'agentPool': value['agentPool'],
        'nickName': value['nickName'],
        'password': value['password'],
        'role': value['role'],
        'tenantId': value['tenantId'],
        'username': value['username'],
    };
}
