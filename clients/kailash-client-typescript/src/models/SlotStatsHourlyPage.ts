/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';
import type { SlotStatsHourly } from './SlotStatsHourly';
import {
    SlotStatsHourlyFromJSON,
    SlotStatsHourlyFromJSONTyped,
    SlotStatsHourlyToJSON,
    SlotStatsHourlyToJSONTyped,
} from './SlotStatsHourly';

export interface SlotStatsHourlyPage {

    items?: Array<SlotStatsHourly>;

    page?: number;

    size?: number;

    total?: number;
}

export function instanceOfSlotStatsHourlyPage(value: object): value is SlotStatsHourlyPage {
    return true;
}

export function SlotStatsHourlyPageFromJSON(json: any): SlotStatsHourlyPage {
    return SlotStatsHourlyPageFromJSONTyped(json, false);
}

export function SlotStatsHourlyPageFromJSONTyped(json: any, ignoreDiscriminator: boolean): SlotStatsHourlyPage {
    if (json == null) {
        return json;
    }
    return {

        'items': json['items'] == null ? undefined : ((json['items'] as Array<any>).map(SlotStatsHourlyFromJSON)),
        'page': json['page'] == null ? undefined : json['page'],
        'size': json['size'] == null ? undefined : json['size'],
        'total': json['total'] == null ? undefined : json['total'],
    };
}

export function SlotStatsHourlyPageToJSON(json: any): SlotStatsHourlyPage {
    return SlotStatsHourlyPageToJSONTyped(json, false);
}

export function SlotStatsHourlyPageToJSONTyped(value?: SlotStatsHourlyPage | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'items': value['items'] == null ? undefined : ((value['items'] as Array<any>).map(SlotStatsHourlyToJSON)),
        'page': value['page'],
        'size': value['size'],
        'total': value['total'],
    };
}
