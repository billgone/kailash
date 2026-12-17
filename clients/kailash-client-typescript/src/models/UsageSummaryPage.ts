/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';
import type { UsageSummaryView } from './UsageSummaryView';
import {
    UsageSummaryViewFromJSON,
    UsageSummaryViewFromJSONTyped,
    UsageSummaryViewToJSON,
    UsageSummaryViewToJSONTyped,
} from './UsageSummaryView';

export interface UsageSummaryPage {

    items?: Array<UsageSummaryView>;

    page?: number;

    size?: number;

    total?: number;
}

export function instanceOfUsageSummaryPage(value: object): value is UsageSummaryPage {
    return true;
}

export function UsageSummaryPageFromJSON(json: any): UsageSummaryPage {
    return UsageSummaryPageFromJSONTyped(json, false);
}

export function UsageSummaryPageFromJSONTyped(json: any, ignoreDiscriminator: boolean): UsageSummaryPage {
    if (json == null) {
        return json;
    }
    return {

        'items': json['items'] == null ? undefined : ((json['items'] as Array<any>).map(UsageSummaryViewFromJSON)),
        'page': json['page'] == null ? undefined : json['page'],
        'size': json['size'] == null ? undefined : json['size'],
        'total': json['total'] == null ? undefined : json['total'],
    };
}

export function UsageSummaryPageToJSON(json: any): UsageSummaryPage {
    return UsageSummaryPageToJSONTyped(json, false);
}

export function UsageSummaryPageToJSONTyped(value?: UsageSummaryPage | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'items': value['items'] == null ? undefined : ((value['items'] as Array<any>).map(UsageSummaryViewToJSON)),
        'page': value['page'],
        'size': value['size'],
        'total': value['total'],
    };
}
