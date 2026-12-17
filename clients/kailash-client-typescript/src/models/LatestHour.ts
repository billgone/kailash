/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';
import type { CategoryDataVolume } from './CategoryDataVolume';
import {
    CategoryDataVolumeFromJSON,
    CategoryDataVolumeFromJSONTyped,
    CategoryDataVolumeToJSON,
    CategoryDataVolumeToJSONTyped,
} from './CategoryDataVolume';

export interface LatestHour {

    categories?: Array<CategoryDataVolume>;

    hourBucket?: Date;
}

export function instanceOfLatestHour(value: object): value is LatestHour {
    return true;
}

export function LatestHourFromJSON(json: any): LatestHour {
    return LatestHourFromJSONTyped(json, false);
}

export function LatestHourFromJSONTyped(json: any, ignoreDiscriminator: boolean): LatestHour {
    if (json == null) {
        return json;
    }
    return {

        'categories': json['categories'] == null ? undefined : ((json['categories'] as Array<any>).map(CategoryDataVolumeFromJSON)),
        'hourBucket': json['hourBucket'] == null ? undefined : (new Date(json['hourBucket'])),
    };
}

export function LatestHourToJSON(json: any): LatestHour {
    return LatestHourToJSONTyped(json, false);
}

export function LatestHourToJSONTyped(value?: LatestHour | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'categories': value['categories'] == null ? undefined : ((value['categories'] as Array<any>).map(CategoryDataVolumeToJSON)),
        'hourBucket': value['hourBucket'] == null ? value['hourBucket'] : value['hourBucket'].toISOString(),
    };
}
