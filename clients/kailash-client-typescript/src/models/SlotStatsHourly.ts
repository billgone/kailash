/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface SlotStatsHourly {

    agentId?: string;

    category?: string;

    docCountLastSum?: number;

    docCountMax?: number;

    hourBucket?: Date;

    owner?: string;

    sampleCount?: number;

    slotCount?: number;

    tenantId?: string;
}

export function instanceOfSlotStatsHourly(value: object): value is SlotStatsHourly {
    return true;
}

export function SlotStatsHourlyFromJSON(json: any): SlotStatsHourly {
    return SlotStatsHourlyFromJSONTyped(json, false);
}

export function SlotStatsHourlyFromJSONTyped(json: any, ignoreDiscriminator: boolean): SlotStatsHourly {
    if (json == null) {
        return json;
    }
    return {

        'agentId': json['agentId'] == null ? undefined : json['agentId'],
        'category': json['category'] == null ? undefined : json['category'],
        'docCountLastSum': json['docCountLastSum'] == null ? undefined : json['docCountLastSum'],
        'docCountMax': json['docCountMax'] == null ? undefined : json['docCountMax'],
        'hourBucket': json['hourBucket'] == null ? undefined : (new Date(json['hourBucket'])),
        'owner': json['owner'] == null ? undefined : json['owner'],
        'sampleCount': json['sampleCount'] == null ? undefined : json['sampleCount'],
        'slotCount': json['slotCount'] == null ? undefined : json['slotCount'],
        'tenantId': json['tenantId'] == null ? undefined : json['tenantId'],
    };
}

export function SlotStatsHourlyToJSON(json: any): SlotStatsHourly {
    return SlotStatsHourlyToJSONTyped(json, false);
}

export function SlotStatsHourlyToJSONTyped(value?: SlotStatsHourly | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'agentId': value['agentId'],
        'category': value['category'],
        'docCountLastSum': value['docCountLastSum'],
        'docCountMax': value['docCountMax'],
        'hourBucket': value['hourBucket'] == null ? value['hourBucket'] : value['hourBucket'].toISOString(),
        'owner': value['owner'],
        'sampleCount': value['sampleCount'],
        'slotCount': value['slotCount'],
        'tenantId': value['tenantId'],
    };
}
