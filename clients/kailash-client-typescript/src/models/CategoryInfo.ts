/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface CategoryInfo {

    category?: string;

    enabled?: boolean;

    healthyCount?: number;

    instanceCount?: number;

    sdkVersion?: string;

    specType?: string;

    supportedVersions?: Array<string>;

    totalCapacity?: number;

    totalUsed?: number;
}

export function instanceOfCategoryInfo(value: object): value is CategoryInfo {
    return true;
}

export function CategoryInfoFromJSON(json: any): CategoryInfo {
    return CategoryInfoFromJSONTyped(json, false);
}

export function CategoryInfoFromJSONTyped(json: any, ignoreDiscriminator: boolean): CategoryInfo {
    if (json == null) {
        return json;
    }
    return {

        'category': json['category'] == null ? undefined : json['category'],
        'enabled': json['enabled'] == null ? undefined : json['enabled'],
        'healthyCount': json['healthyCount'] == null ? undefined : json['healthyCount'],
        'instanceCount': json['instanceCount'] == null ? undefined : json['instanceCount'],
        'sdkVersion': json['sdkVersion'] == null ? undefined : json['sdkVersion'],
        'specType': json['specType'] == null ? undefined : json['specType'],
        'supportedVersions': json['supportedVersions'] == null ? undefined : json['supportedVersions'],
        'totalCapacity': json['totalCapacity'] == null ? undefined : json['totalCapacity'],
        'totalUsed': json['totalUsed'] == null ? undefined : json['totalUsed'],
    };
}

export function CategoryInfoToJSON(json: any): CategoryInfo {
    return CategoryInfoToJSONTyped(json, false);
}

export function CategoryInfoToJSONTyped(value?: CategoryInfo | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'category': value['category'],
        'enabled': value['enabled'],
        'healthyCount': value['healthyCount'],
        'instanceCount': value['instanceCount'],
        'sdkVersion': value['sdkVersion'],
        'specType': value['specType'],
        'supportedVersions': value['supportedVersions'],
        'totalCapacity': value['totalCapacity'],
        'totalUsed': value['totalUsed'],
    };
}
