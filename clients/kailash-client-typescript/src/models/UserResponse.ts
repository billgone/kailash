/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface UserResponse {

    agentPool?: string;

    createdAt?: Date;

    id?: string;

    nickName?: string;

    role?: string;

    tenantId?: string;

    username?: string;
}

export function instanceOfUserResponse(value: object): value is UserResponse {
    return true;
}

export function UserResponseFromJSON(json: any): UserResponse {
    return UserResponseFromJSONTyped(json, false);
}

export function UserResponseFromJSONTyped(json: any, ignoreDiscriminator: boolean): UserResponse {
    if (json == null) {
        return json;
    }
    return {

        'agentPool': json['agentPool'] == null ? undefined : json['agentPool'],
        'createdAt': json['createdAt'] == null ? undefined : (new Date(json['createdAt'])),
        'id': json['id'] == null ? undefined : json['id'],
        'nickName': json['nickName'] == null ? undefined : json['nickName'],
        'role': json['role'] == null ? undefined : json['role'],
        'tenantId': json['tenantId'] == null ? undefined : json['tenantId'],
        'username': json['username'] == null ? undefined : json['username'],
    };
}

export function UserResponseToJSON(json: any): UserResponse {
    return UserResponseToJSONTyped(json, false);
}

export function UserResponseToJSONTyped(value?: UserResponse | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'agentPool': value['agentPool'],
        'createdAt': value['createdAt'] == null ? value['createdAt'] : value['createdAt'].toISOString(),
        'id': value['id'],
        'nickName': value['nickName'],
        'role': value['role'],
        'tenantId': value['tenantId'],
        'username': value['username'],
    };
}
