/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';
import type { SlotCredentials } from './SlotCredentials';
import {
    SlotCredentialsFromJSON,
    SlotCredentialsFromJSONTyped,
    SlotCredentialsToJSON,
    SlotCredentialsToJSONTyped,
} from './SlotCredentials';
import type { ResourceConnection } from './ResourceConnection';
import {
    ResourceConnectionFromJSON,
    ResourceConnectionFromJSONTyped,
    ResourceConnectionToJSON,
    ResourceConnectionToJSONTyped,
} from './ResourceConnection';

export interface SlotView {

    callerApp?: string;

    callerRun?: string;

    category?: string;

    connection?: ResourceConnection;

    createdAt?: Date;

    credentials?: SlotCredentials;

    expiresAt: Date;

    ownerNickName?: string;

    ownerUsername?: string;

    provider?: boolean;

    resourceName: string;

    site?: string;

    slotId: string;

    status?: SlotViewStatusEnum;

    tenantId?: string;

    urls?: { [key: string]: string; };
}

export const SlotViewStatusEnum = {
    Allocating: 'ALLOCATING',
    Allocated: 'ALLOCATED',
    Provisioning: 'PROVISIONING',
    Provisioned: 'PROVISIONED',
    Failed: 'FAILED',
    Releasing: 'RELEASING',
    Snapshotting: 'SNAPSHOTTING',
    Restoring: 'RESTORING'
} as const;
export type SlotViewStatusEnum = typeof SlotViewStatusEnum[keyof typeof SlotViewStatusEnum];

export function instanceOfSlotView(value: object): value is SlotView {
    if (!('expiresAt' in value) || value['expiresAt'] === undefined) return false;
    if (!('resourceName' in value) || value['resourceName'] === undefined) return false;
    if (!('slotId' in value) || value['slotId'] === undefined) return false;
    return true;
}

export function SlotViewFromJSON(json: any): SlotView {
    return SlotViewFromJSONTyped(json, false);
}

export function SlotViewFromJSONTyped(json: any, ignoreDiscriminator: boolean): SlotView {
    if (json == null) {
        return json;
    }
    return {

        'callerApp': json['callerApp'] == null ? undefined : json['callerApp'],
        'callerRun': json['callerRun'] == null ? undefined : json['callerRun'],
        'category': json['category'] == null ? undefined : json['category'],
        'connection': json['connection'] == null ? undefined : ResourceConnectionFromJSON(json['connection']),
        'createdAt': json['createdAt'] == null ? undefined : (new Date(json['createdAt'])),
        'credentials': json['credentials'] == null ? undefined : SlotCredentialsFromJSON(json['credentials']),
        'expiresAt': (new Date(json['expiresAt'])),
        'ownerNickName': json['ownerNickName'] == null ? undefined : json['ownerNickName'],
        'ownerUsername': json['ownerUsername'] == null ? undefined : json['ownerUsername'],
        'provider': json['provider'] == null ? undefined : json['provider'],
        'resourceName': json['resourceName'],
        'site': json['site'] == null ? undefined : json['site'],
        'slotId': json['slotId'],
        'status': json['status'] == null ? undefined : json['status'],
        'tenantId': json['tenantId'] == null ? undefined : json['tenantId'],
        'urls': json['urls'] == null ? undefined : json['urls'],
    };
}

export function SlotViewToJSON(json: any): SlotView {
    return SlotViewToJSONTyped(json, false);
}

export function SlotViewToJSONTyped(value?: SlotView | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'callerApp': value['callerApp'],
        'callerRun': value['callerRun'],
        'category': value['category'],
        'connection': ResourceConnectionToJSON(value['connection']),
        'createdAt': value['createdAt'] == null ? value['createdAt'] : value['createdAt'].toISOString(),
        'credentials': SlotCredentialsToJSON(value['credentials']),
        'expiresAt': value['expiresAt'].toISOString(),
        'ownerNickName': value['ownerNickName'],
        'ownerUsername': value['ownerUsername'],
        'provider': value['provider'],
        'resourceName': value['resourceName'],
        'site': value['site'],
        'slotId': value['slotId'],
        'status': value['status'],
        'tenantId': value['tenantId'],
        'urls': value['urls'],
    };
}
