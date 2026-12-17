/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';
import type { GaugeFieldDoc } from './GaugeFieldDoc';
import {
    GaugeFieldDocFromJSON,
    GaugeFieldDocFromJSONTyped,
    GaugeFieldDocToJSON,
    GaugeFieldDocToJSONTyped,
} from './GaugeFieldDoc';
import type { SpecFieldDoc } from './SpecFieldDoc';
import {
    SpecFieldDocFromJSON,
    SpecFieldDocFromJSONTyped,
    SpecFieldDocToJSON,
    SpecFieldDocToJSONTyped,
} from './SpecFieldDoc';

export interface CategoryDetail {

    category?: string;

    description?: string;

    enabled?: boolean;

    gaugeFields?: Array<GaugeFieldDoc>;

    healthyCount?: number;

    instanceCount?: number;

    sdkVersion?: string;

    seedFields?: Array<SpecFieldDoc>;

    specFields?: Array<SpecFieldDoc>;

    specType?: string;

    supportedVersions?: Array<string>;

    totalCapacity?: number;

    totalUsed?: number;

    usage?: string;
}

export function instanceOfCategoryDetail(value: object): value is CategoryDetail {
    return true;
}

export function CategoryDetailFromJSON(json: any): CategoryDetail {
    return CategoryDetailFromJSONTyped(json, false);
}

export function CategoryDetailFromJSONTyped(json: any, ignoreDiscriminator: boolean): CategoryDetail {
    if (json == null) {
        return json;
    }
    return {

        'category': json['category'] == null ? undefined : json['category'],
        'description': json['description'] == null ? undefined : json['description'],
        'enabled': json['enabled'] == null ? undefined : json['enabled'],
        'gaugeFields': json['gaugeFields'] == null ? undefined : ((json['gaugeFields'] as Array<any>).map(GaugeFieldDocFromJSON)),
        'healthyCount': json['healthyCount'] == null ? undefined : json['healthyCount'],
        'instanceCount': json['instanceCount'] == null ? undefined : json['instanceCount'],
        'sdkVersion': json['sdkVersion'] == null ? undefined : json['sdkVersion'],
        'seedFields': json['seedFields'] == null ? undefined : ((json['seedFields'] as Array<any>).map(SpecFieldDocFromJSON)),
        'specFields': json['specFields'] == null ? undefined : ((json['specFields'] as Array<any>).map(SpecFieldDocFromJSON)),
        'specType': json['specType'] == null ? undefined : json['specType'],
        'supportedVersions': json['supportedVersions'] == null ? undefined : json['supportedVersions'],
        'totalCapacity': json['totalCapacity'] == null ? undefined : json['totalCapacity'],
        'totalUsed': json['totalUsed'] == null ? undefined : json['totalUsed'],
        'usage': json['usage'] == null ? undefined : json['usage'],
    };
}

export function CategoryDetailToJSON(json: any): CategoryDetail {
    return CategoryDetailToJSONTyped(json, false);
}

export function CategoryDetailToJSONTyped(value?: CategoryDetail | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'category': value['category'],
        'description': value['description'],
        'enabled': value['enabled'],
        'gaugeFields': value['gaugeFields'] == null ? undefined : ((value['gaugeFields'] as Array<any>).map(GaugeFieldDocToJSON)),
        'healthyCount': value['healthyCount'],
        'instanceCount': value['instanceCount'],
        'sdkVersion': value['sdkVersion'],
        'seedFields': value['seedFields'] == null ? undefined : ((value['seedFields'] as Array<any>).map(SpecFieldDocToJSON)),
        'specFields': value['specFields'] == null ? undefined : ((value['specFields'] as Array<any>).map(SpecFieldDocToJSON)),
        'specType': value['specType'],
        'supportedVersions': value['supportedVersions'],
        'totalCapacity': value['totalCapacity'],
        'totalUsed': value['totalUsed'],
        'usage': value['usage'],
    };
}
