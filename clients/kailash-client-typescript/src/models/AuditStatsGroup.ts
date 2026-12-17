/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';
import type { AuditStatsBucket } from './AuditStatsBucket';
import {
    AuditStatsBucketFromJSON,
    AuditStatsBucketFromJSONTyped,
    AuditStatsBucketToJSON,
    AuditStatsBucketToJSONTyped,
} from './AuditStatsBucket';

export interface AuditStatsGroup {

    acquireCount?: number;

    acquireFailureCount?: number;

    avgLifetimeMs?: number;

    buckets?: Array<AuditStatsBucket>;

    key?: string;

    maxLifetimeMs?: number;

    releaseCount?: number;

    totalLifetimeMs?: number;
}

export function instanceOfAuditStatsGroup(value: object): value is AuditStatsGroup {
    return true;
}

export function AuditStatsGroupFromJSON(json: any): AuditStatsGroup {
    return AuditStatsGroupFromJSONTyped(json, false);
}

export function AuditStatsGroupFromJSONTyped(json: any, ignoreDiscriminator: boolean): AuditStatsGroup {
    if (json == null) {
        return json;
    }
    return {

        'acquireCount': json['acquireCount'] == null ? undefined : json['acquireCount'],
        'acquireFailureCount': json['acquireFailureCount'] == null ? undefined : json['acquireFailureCount'],
        'avgLifetimeMs': json['avgLifetimeMs'] == null ? undefined : json['avgLifetimeMs'],
        'buckets': json['buckets'] == null ? undefined : ((json['buckets'] as Array<any>).map(AuditStatsBucketFromJSON)),
        'key': json['key'] == null ? undefined : json['key'],
        'maxLifetimeMs': json['maxLifetimeMs'] == null ? undefined : json['maxLifetimeMs'],
        'releaseCount': json['releaseCount'] == null ? undefined : json['releaseCount'],
        'totalLifetimeMs': json['totalLifetimeMs'] == null ? undefined : json['totalLifetimeMs'],
    };
}

export function AuditStatsGroupToJSON(json: any): AuditStatsGroup {
    return AuditStatsGroupToJSONTyped(json, false);
}

export function AuditStatsGroupToJSONTyped(value?: AuditStatsGroup | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'acquireCount': value['acquireCount'],
        'acquireFailureCount': value['acquireFailureCount'],
        'avgLifetimeMs': value['avgLifetimeMs'],
        'buckets': value['buckets'] == null ? undefined : ((value['buckets'] as Array<any>).map(AuditStatsBucketToJSON)),
        'key': value['key'],
        'maxLifetimeMs': value['maxLifetimeMs'],
        'releaseCount': value['releaseCount'],
        'totalLifetimeMs': value['totalLifetimeMs'],
    };
}
