/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';
import type { AuditStatsGroup } from './AuditStatsGroup';
import {
    AuditStatsGroupFromJSON,
    AuditStatsGroupFromJSONTyped,
    AuditStatsGroupToJSON,
    AuditStatsGroupToJSONTyped,
} from './AuditStatsGroup';

export interface AuditStatsResult {

    from?: Date;

    granularity?: AuditStatsResultGranularityEnum;

    groupBy?: string;

    groups?: Array<AuditStatsGroup>;

    to?: Date;
}

export const AuditStatsResultGranularityEnum = {
    Hour: 'HOUR',
    Day: 'DAY'
} as const;
export type AuditStatsResultGranularityEnum = typeof AuditStatsResultGranularityEnum[keyof typeof AuditStatsResultGranularityEnum];

export function instanceOfAuditStatsResult(value: object): value is AuditStatsResult {
    return true;
}

export function AuditStatsResultFromJSON(json: any): AuditStatsResult {
    return AuditStatsResultFromJSONTyped(json, false);
}

export function AuditStatsResultFromJSONTyped(json: any, ignoreDiscriminator: boolean): AuditStatsResult {
    if (json == null) {
        return json;
    }
    return {

        'from': json['from'] == null ? undefined : (new Date(json['from'])),
        'granularity': json['granularity'] == null ? undefined : json['granularity'],
        'groupBy': json['groupBy'] == null ? undefined : json['groupBy'],
        'groups': json['groups'] == null ? undefined : ((json['groups'] as Array<any>).map(AuditStatsGroupFromJSON)),
        'to': json['to'] == null ? undefined : (new Date(json['to'])),
    };
}

export function AuditStatsResultToJSON(json: any): AuditStatsResult {
    return AuditStatsResultToJSONTyped(json, false);
}

export function AuditStatsResultToJSONTyped(value?: AuditStatsResult | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'from': value['from'] == null ? value['from'] : value['from'].toISOString(),
        'granularity': value['granularity'],
        'groupBy': value['groupBy'],
        'groups': value['groups'] == null ? undefined : ((value['groups'] as Array<any>).map(AuditStatsGroupToJSON)),
        'to': value['to'] == null ? value['to'] : value['to'].toISOString(),
    };
}
