/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface UpdateTenantRequest {

    providerFallback: boolean;

    providerSlotQuota?: number;

    sitePriority?: Array<string>;
}

export function instanceOfUpdateTenantRequest(value: object): value is UpdateTenantRequest {
    if (!('providerFallback' in value) || value['providerFallback'] === undefined) return false;
    return true;
}

export function UpdateTenantRequestFromJSON(json: any): UpdateTenantRequest {
    return UpdateTenantRequestFromJSONTyped(json, false);
}

export function UpdateTenantRequestFromJSONTyped(json: any, ignoreDiscriminator: boolean): UpdateTenantRequest {
    if (json == null) {
        return json;
    }
    return {

        'providerFallback': json['providerFallback'],
        'providerSlotQuota': json['providerSlotQuota'] == null ? undefined : json['providerSlotQuota'],
        'sitePriority': json['sitePriority'] == null ? undefined : json['sitePriority'],
    };
}

export function UpdateTenantRequestToJSON(json: any): UpdateTenantRequest {
    return UpdateTenantRequestToJSONTyped(json, false);
}

export function UpdateTenantRequestToJSONTyped(value?: UpdateTenantRequest | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'providerFallback': value['providerFallback'],
        'providerSlotQuota': value['providerSlotQuota'],
        'sitePriority': value['sitePriority'],
    };
}
