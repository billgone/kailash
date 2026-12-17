/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface HealthProbe {

    healthDetail?: string;

    probedAt?: Date;

    slotId?: string;

    status?: HealthProbeStatusEnum;
}

export const HealthProbeStatusEnum = {
    Allocating: 'ALLOCATING',
    Allocated: 'ALLOCATED',
    Provisioning: 'PROVISIONING',
    Provisioned: 'PROVISIONED',
    Failed: 'FAILED',
    Releasing: 'RELEASING',
    Snapshotting: 'SNAPSHOTTING',
    Restoring: 'RESTORING'
} as const;
export type HealthProbeStatusEnum = typeof HealthProbeStatusEnum[keyof typeof HealthProbeStatusEnum];

export function instanceOfHealthProbe(value: object): value is HealthProbe {
    return true;
}

export function HealthProbeFromJSON(json: any): HealthProbe {
    return HealthProbeFromJSONTyped(json, false);
}

export function HealthProbeFromJSONTyped(json: any, ignoreDiscriminator: boolean): HealthProbe {
    if (json == null) {
        return json;
    }
    return {

        'healthDetail': json['healthDetail'] == null ? undefined : json['healthDetail'],
        'probedAt': json['probedAt'] == null ? undefined : (new Date(json['probedAt'])),
        'slotId': json['slotId'] == null ? undefined : json['slotId'],
        'status': json['status'] == null ? undefined : json['status'],
    };
}

export function HealthProbeToJSON(json: any): HealthProbe {
    return HealthProbeToJSONTyped(json, false);
}

export function HealthProbeToJSONTyped(value?: HealthProbe | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'healthDetail': value['healthDetail'],
        'probedAt': value['probedAt'] == null ? value['probedAt'] : value['probedAt'].toISOString(),
        'slotId': value['slotId'],
        'status': value['status'],
    };
}
