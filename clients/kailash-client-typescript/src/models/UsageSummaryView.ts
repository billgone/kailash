/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';
import type { LatestHour } from './LatestHour';
import {
    LatestHourFromJSON,
    LatestHourFromJSONTyped,
    LatestHourToJSON,
    LatestHourToJSONTyped,
} from './LatestHour';

export interface UsageSummaryView {

    acquireCount?: number;

    acquireFailureCount?: number;

    avgLifetimeMs?: number;

    latestHour?: LatestHour;

    maxLifetimeMs?: number;

    ownerUserId?: string;

    releaseCount?: number;

    snapshotBytesTotal?: number;

    snapshotCount?: number;

    totalLifetimeMs?: number;

    username?: string;
}

export function instanceOfUsageSummaryView(value: object): value is UsageSummaryView {
    return true;
}

export function UsageSummaryViewFromJSON(json: any): UsageSummaryView {
    return UsageSummaryViewFromJSONTyped(json, false);
}

export function UsageSummaryViewFromJSONTyped(json: any, ignoreDiscriminator: boolean): UsageSummaryView {
    if (json == null) {
        return json;
    }
    return {

        'acquireCount': json['acquireCount'] == null ? undefined : json['acquireCount'],
        'acquireFailureCount': json['acquireFailureCount'] == null ? undefined : json['acquireFailureCount'],
        'avgLifetimeMs': json['avgLifetimeMs'] == null ? undefined : json['avgLifetimeMs'],
        'latestHour': json['latestHour'] == null ? undefined : LatestHourFromJSON(json['latestHour']),
        'maxLifetimeMs': json['maxLifetimeMs'] == null ? undefined : json['maxLifetimeMs'],
        'ownerUserId': json['ownerUserId'] == null ? undefined : json['ownerUserId'],
        'releaseCount': json['releaseCount'] == null ? undefined : json['releaseCount'],
        'snapshotBytesTotal': json['snapshotBytesTotal'] == null ? undefined : json['snapshotBytesTotal'],
        'snapshotCount': json['snapshotCount'] == null ? undefined : json['snapshotCount'],
        'totalLifetimeMs': json['totalLifetimeMs'] == null ? undefined : json['totalLifetimeMs'],
        'username': json['username'] == null ? undefined : json['username'],
    };
}

export function UsageSummaryViewToJSON(json: any): UsageSummaryView {
    return UsageSummaryViewToJSONTyped(json, false);
}

export function UsageSummaryViewToJSONTyped(value?: UsageSummaryView | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'acquireCount': value['acquireCount'],
        'acquireFailureCount': value['acquireFailureCount'],
        'avgLifetimeMs': value['avgLifetimeMs'],
        'latestHour': LatestHourToJSON(value['latestHour']),
        'maxLifetimeMs': value['maxLifetimeMs'],
        'ownerUserId': value['ownerUserId'],
        'releaseCount': value['releaseCount'],
        'snapshotBytesTotal': value['snapshotBytesTotal'],
        'snapshotCount': value['snapshotCount'],
        'totalLifetimeMs': value['totalLifetimeMs'],
        'username': value['username'],
    };
}
