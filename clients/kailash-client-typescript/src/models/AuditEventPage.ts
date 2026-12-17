/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';
import type { AuditEventView } from './AuditEventView';
import {
    AuditEventViewFromJSON,
    AuditEventViewFromJSONTyped,
    AuditEventViewToJSON,
    AuditEventViewToJSONTyped,
} from './AuditEventView';

export interface AuditEventPage {

    items?: Array<AuditEventView>;

    page?: number;

    size?: number;

    total?: number;
}

export function instanceOfAuditEventPage(value: object): value is AuditEventPage {
    return true;
}

export function AuditEventPageFromJSON(json: any): AuditEventPage {
    return AuditEventPageFromJSONTyped(json, false);
}

export function AuditEventPageFromJSONTyped(json: any, ignoreDiscriminator: boolean): AuditEventPage {
    if (json == null) {
        return json;
    }
    return {

        'items': json['items'] == null ? undefined : ((json['items'] as Array<any>).map(AuditEventViewFromJSON)),
        'page': json['page'] == null ? undefined : json['page'],
        'size': json['size'] == null ? undefined : json['size'],
        'total': json['total'] == null ? undefined : json['total'],
    };
}

export function AuditEventPageToJSON(json: any): AuditEventPage {
    return AuditEventPageToJSONTyped(json, false);
}

export function AuditEventPageToJSONTyped(value?: AuditEventPage | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'items': value['items'] == null ? undefined : ((value['items'] as Array<any>).map(AuditEventViewToJSON)),
        'page': value['page'],
        'size': value['size'],
        'total': value['total'],
    };
}
