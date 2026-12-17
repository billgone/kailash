/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface Snapshot {

    agentId?: string;

    autoDeleteOnRelease?: boolean;

    category?: string;

    createdAt?: Date;

    sizeBytes?: number;

    slotId?: string;

    snapshotId?: string;

    tenantId?: string;
}

export function instanceOfSnapshot(value: object): value is Snapshot {
    return true;
}

export function SnapshotFromJSON(json: any): Snapshot {
    return SnapshotFromJSONTyped(json, false);
}

export function SnapshotFromJSONTyped(json: any, ignoreDiscriminator: boolean): Snapshot {
    if (json == null) {
        return json;
    }
    return {

        'agentId': json['agentId'] == null ? undefined : json['agentId'],
        'autoDeleteOnRelease': json['autoDeleteOnRelease'] == null ? undefined : json['autoDeleteOnRelease'],
        'category': json['category'] == null ? undefined : json['category'],
        'createdAt': json['createdAt'] == null ? undefined : (new Date(json['createdAt'])),
        'sizeBytes': json['sizeBytes'] == null ? undefined : json['sizeBytes'],
        'slotId': json['slotId'] == null ? undefined : json['slotId'],
        'snapshotId': json['snapshotId'] == null ? undefined : json['snapshotId'],
        'tenantId': json['tenantId'] == null ? undefined : json['tenantId'],
    };
}

export function SnapshotToJSON(json: any): Snapshot {
    return SnapshotToJSONTyped(json, false);
}

export function SnapshotToJSONTyped(value?: Snapshot | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'agentId': value['agentId'],
        'autoDeleteOnRelease': value['autoDeleteOnRelease'],
        'category': value['category'],
        'createdAt': value['createdAt'] == null ? value['createdAt'] : value['createdAt'].toISOString(),
        'sizeBytes': value['sizeBytes'],
        'slotId': value['slotId'],
        'snapshotId': value['snapshotId'],
        'tenantId': value['tenantId'],
    };
}
