/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface CreateTenantRequest {

    providerFallback: boolean;

    providerSlotQuota?: number;

    sitePriority?: Array<string>;

    tenantId: string;
}

export function instanceOfCreateTenantRequest(value: object): value is CreateTenantRequest {
    if (!('providerFallback' in value) || value['providerFallback'] === undefined) return false;
    if (!('tenantId' in value) || value['tenantId'] === undefined) return false;
    return true;
}

export function CreateTenantRequestFromJSON(json: any): CreateTenantRequest {
    return CreateTenantRequestFromJSONTyped(json, false);
}

export function CreateTenantRequestFromJSONTyped(json: any, ignoreDiscriminator: boolean): CreateTenantRequest {
    if (json == null) {
        return json;
    }
    return {

        'providerFallback': json['providerFallback'],
        'providerSlotQuota': json['providerSlotQuota'] == null ? undefined : json['providerSlotQuota'],
        'sitePriority': json['sitePriority'] == null ? undefined : json['sitePriority'],
        'tenantId': json['tenantId'],
    };
}

export function CreateTenantRequestToJSON(json: any): CreateTenantRequest {
    return CreateTenantRequestToJSONTyped(json, false);
}

export function CreateTenantRequestToJSONTyped(value?: CreateTenantRequest | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'providerFallback': value['providerFallback'],
        'providerSlotQuota': value['providerSlotQuota'],
        'sitePriority': value['sitePriority'],
        'tenantId': value['tenantId'],
    };
}
