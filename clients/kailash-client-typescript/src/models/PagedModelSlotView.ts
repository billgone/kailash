/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';
import type { PageMetadata } from './PageMetadata';
import {
    PageMetadataFromJSON,
    PageMetadataFromJSONTyped,
    PageMetadataToJSON,
    PageMetadataToJSONTyped,
} from './PageMetadata';
import type { SlotView } from './SlotView';
import {
    SlotViewFromJSON,
    SlotViewFromJSONTyped,
    SlotViewToJSON,
    SlotViewToJSONTyped,
} from './SlotView';

export interface PagedModelSlotView {

    content?: Array<SlotView>;

    page?: PageMetadata;
}

export function instanceOfPagedModelSlotView(value: object): value is PagedModelSlotView {
    return true;
}

export function PagedModelSlotViewFromJSON(json: any): PagedModelSlotView {
    return PagedModelSlotViewFromJSONTyped(json, false);
}

export function PagedModelSlotViewFromJSONTyped(json: any, ignoreDiscriminator: boolean): PagedModelSlotView {
    if (json == null) {
        return json;
    }
    return {

        'content': json['content'] == null ? undefined : ((json['content'] as Array<any>).map(SlotViewFromJSON)),
        'page': json['page'] == null ? undefined : PageMetadataFromJSON(json['page']),
    };
}

export function PagedModelSlotViewToJSON(json: any): PagedModelSlotView {
    return PagedModelSlotViewToJSONTyped(json, false);
}

export function PagedModelSlotViewToJSONTyped(value?: PagedModelSlotView | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'content': value['content'] == null ? undefined : ((value['content'] as Array<any>).map(SlotViewToJSON)),
        'page': PageMetadataToJSON(value['page']),
    };
}
