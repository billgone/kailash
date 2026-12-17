/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface CategoryDataVolume {

    category?: string;

    docCountLastSum?: number;
}

export function instanceOfCategoryDataVolume(value: object): value is CategoryDataVolume {
    return true;
}

export function CategoryDataVolumeFromJSON(json: any): CategoryDataVolume {
    return CategoryDataVolumeFromJSONTyped(json, false);
}

export function CategoryDataVolumeFromJSONTyped(json: any, ignoreDiscriminator: boolean): CategoryDataVolume {
    if (json == null) {
        return json;
    }
    return {

        'category': json['category'] == null ? undefined : json['category'],
        'docCountLastSum': json['docCountLastSum'] == null ? undefined : json['docCountLastSum'],
    };
}

export function CategoryDataVolumeToJSON(json: any): CategoryDataVolume {
    return CategoryDataVolumeToJSONTyped(json, false);
}

export function CategoryDataVolumeToJSONTyped(value?: CategoryDataVolume | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'category': value['category'],
        'docCountLastSum': value['docCountLastSum'],
    };
}
