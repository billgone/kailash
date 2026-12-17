/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';
import type { SlotStatsSample } from './SlotStatsSample';
import {
    SlotStatsSampleFromJSON,
    SlotStatsSampleFromJSONTyped,
    SlotStatsSampleToJSON,
    SlotStatsSampleToJSONTyped,
} from './SlotStatsSample';

export interface SlotStatsSamplePage {

    items?: Array<SlotStatsSample>;

    page?: number;

    size?: number;

    total?: number;
}

export function instanceOfSlotStatsSamplePage(value: object): value is SlotStatsSamplePage {
    return true;
}

export function SlotStatsSamplePageFromJSON(json: any): SlotStatsSamplePage {
    return SlotStatsSamplePageFromJSONTyped(json, false);
}

export function SlotStatsSamplePageFromJSONTyped(json: any, ignoreDiscriminator: boolean): SlotStatsSamplePage {
    if (json == null) {
        return json;
    }
    return {

        'items': json['items'] == null ? undefined : ((json['items'] as Array<any>).map(SlotStatsSampleFromJSON)),
        'page': json['page'] == null ? undefined : json['page'],
        'size': json['size'] == null ? undefined : json['size'],
        'total': json['total'] == null ? undefined : json['total'],
    };
}

export function SlotStatsSamplePageToJSON(json: any): SlotStatsSamplePage {
    return SlotStatsSamplePageToJSONTyped(json, false);
}

export function SlotStatsSamplePageToJSONTyped(value?: SlotStatsSamplePage | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'items': value['items'] == null ? undefined : ((value['items'] as Array<any>).map(SlotStatsSampleToJSON)),
        'page': value['page'],
        'size': value['size'],
        'total': value['total'],
    };
}
