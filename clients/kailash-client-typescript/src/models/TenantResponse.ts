/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface TenantResponse {

    createdAt?: Date;

    providerFallback?: boolean;

    providerSlotQuota?: number;

    sitePriority?: Array<string>;

    tenantId?: string;

    updatedAt?: Date;
}

export function instanceOfTenantResponse(value: object): value is TenantResponse {
    return true;
}

export function TenantResponseFromJSON(json: any): TenantResponse {
    return TenantResponseFromJSONTyped(json, false);
}

export function TenantResponseFromJSONTyped(json: any, ignoreDiscriminator: boolean): TenantResponse {
    if (json == null) {
        return json;
    }
    return {

        'createdAt': json['createdAt'] == null ? undefined : (new Date(json['createdAt'])),
        'providerFallback': json['providerFallback'] == null ? undefined : json['providerFallback'],
        'providerSlotQuota': json['providerSlotQuota'] == null ? undefined : json['providerSlotQuota'],
        'sitePriority': json['sitePriority'] == null ? undefined : json['sitePriority'],
        'tenantId': json['tenantId'] == null ? undefined : json['tenantId'],
        'updatedAt': json['updatedAt'] == null ? undefined : (new Date(json['updatedAt'])),
    };
}

export function TenantResponseToJSON(json: any): TenantResponse {
    return TenantResponseToJSONTyped(json, false);
}

export function TenantResponseToJSONTyped(value?: TenantResponse | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'createdAt': value['createdAt'] == null ? value['createdAt'] : value['createdAt'].toISOString(),
        'providerFallback': value['providerFallback'],
        'providerSlotQuota': value['providerSlotQuota'],
        'sitePriority': value['sitePriority'],
        'tenantId': value['tenantId'],
        'updatedAt': value['updatedAt'] == null ? value['updatedAt'] : value['updatedAt'].toISOString(),
    };
}
