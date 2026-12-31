/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';
import type { InstanceDescriptor } from './InstanceDescriptor';
import {
    InstanceDescriptorFromJSON,
    InstanceDescriptorFromJSONTyped,
    InstanceDescriptorToJSON,
    InstanceDescriptorToJSONTyped,
} from './InstanceDescriptor';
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

export interface Slot {

    category?: string;

    connection?: ResourceConnection;

    credentials?: SlotCredentials;

    expiresAt: Date;

    instance?: InstanceDescriptor;

    provider?: boolean;

    resourceName: string;

    site?: string;

    slotId: string;

    status?: SlotStatusEnum;

    tenantId?: string;

    urls?: { [key: string]: string; };
}

export const SlotStatusEnum = {
    Allocating: 'ALLOCATING',
    Allocated: 'ALLOCATED',
    Provisioning: 'PROVISIONING',
    Provisioned: 'PROVISIONED',
    Failed: 'FAILED',
    Releasing: 'RELEASING',
    Snapshotting: 'SNAPSHOTTING',
    Restoring: 'RESTORING'
} as const;
export type SlotStatusEnum = typeof SlotStatusEnum[keyof typeof SlotStatusEnum];

export function instanceOfSlot(value: object): value is Slot {
    if (!('expiresAt' in value) || value['expiresAt'] === undefined) return false;
    if (!('resourceName' in value) || value['resourceName'] === undefined) return false;
    if (!('slotId' in value) || value['slotId'] === undefined) return false;
    return true;
}

export function SlotFromJSON(json: any): Slot {
    return SlotFromJSONTyped(json, false);
}

export function SlotFromJSONTyped(json: any, ignoreDiscriminator: boolean): Slot {
    if (json == null) {
        return json;
    }
    return {

        'category': json['category'] == null ? undefined : json['category'],
        'connection': json['connection'] == null ? undefined : ResourceConnectionFromJSON(json['connection']),
        'credentials': json['credentials'] == null ? undefined : SlotCredentialsFromJSON(json['credentials']),
        'expiresAt': (new Date(json['expiresAt'])),
        'instance': json['instance'] == null ? undefined : InstanceDescriptorFromJSON(json['instance']),
        'provider': json['provider'] == null ? undefined : json['provider'],
        'resourceName': json['resourceName'],
        'site': json['site'] == null ? undefined : json['site'],
        'slotId': json['slotId'],
        'status': json['status'] == null ? undefined : json['status'],
        'tenantId': json['tenantId'] == null ? undefined : json['tenantId'],
        'urls': json['urls'] == null ? undefined : json['urls'],
    };
}

export function SlotToJSON(json: any): Slot {
    return SlotToJSONTyped(json, false);
}

export function SlotToJSONTyped(value?: Slot | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'category': value['category'],
        'connection': ResourceConnectionToJSON(value['connection']),
        'credentials': SlotCredentialsToJSON(value['credentials']),
        'expiresAt': value['expiresAt'].toISOString(),
        'instance': InstanceDescriptorToJSON(value['instance']),
        'provider': value['provider'],
        'resourceName': value['resourceName'],
        'site': value['site'],
        'slotId': value['slotId'],
        'status': value['status'],
        'tenantId': value['tenantId'],
        'urls': value['urls'],
    };
}
