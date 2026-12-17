/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface AuditStatsBucket {

    acquireCount?: number;

    acquireFailureCount?: number;

    avgLifetimeMs?: number;

    bucketStart?: Date;

    maxLifetimeMs?: number;

    releaseCount?: number;

    totalLifetimeMs?: number;
}

export function instanceOfAuditStatsBucket(value: object): value is AuditStatsBucket {
    return true;
}

export function AuditStatsBucketFromJSON(json: any): AuditStatsBucket {
    return AuditStatsBucketFromJSONTyped(json, false);
}

export function AuditStatsBucketFromJSONTyped(json: any, ignoreDiscriminator: boolean): AuditStatsBucket {
    if (json == null) {
        return json;
    }
    return {

        'acquireCount': json['acquireCount'] == null ? undefined : json['acquireCount'],
        'acquireFailureCount': json['acquireFailureCount'] == null ? undefined : json['acquireFailureCount'],
        'avgLifetimeMs': json['avgLifetimeMs'] == null ? undefined : json['avgLifetimeMs'],
        'bucketStart': json['bucketStart'] == null ? undefined : (new Date(json['bucketStart'])),
        'maxLifetimeMs': json['maxLifetimeMs'] == null ? undefined : json['maxLifetimeMs'],
        'releaseCount': json['releaseCount'] == null ? undefined : json['releaseCount'],
        'totalLifetimeMs': json['totalLifetimeMs'] == null ? undefined : json['totalLifetimeMs'],
    };
}

export function AuditStatsBucketToJSON(json: any): AuditStatsBucket {
    return AuditStatsBucketToJSONTyped(json, false);
}

export function AuditStatsBucketToJSONTyped(value?: AuditStatsBucket | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'acquireCount': value['acquireCount'],
        'acquireFailureCount': value['acquireFailureCount'],
        'avgLifetimeMs': value['avgLifetimeMs'],
        'bucketStart': value['bucketStart'] == null ? value['bucketStart'] : value['bucketStart'].toISOString(),
        'maxLifetimeMs': value['maxLifetimeMs'],
        'releaseCount': value['releaseCount'],
        'totalLifetimeMs': value['totalLifetimeMs'],
    };
}
