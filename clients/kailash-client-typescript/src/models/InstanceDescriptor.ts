/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface InstanceDescriptor {

    activeSlots?: number;

    agentId?: string;

    capacity?: number;

    category?: string;

    endpoint?: string;

    gauges?: { [key: string]: number; };

    healthy?: boolean;

    lastProbeDetail?: string;

    lastProbedAt?: Date;

    managementUrl?: string;

    name?: string;

    site?: string;

    tenantId?: string;

    version?: string;
}

export function instanceOfInstanceDescriptor(value: object): value is InstanceDescriptor {
    return true;
}

export function InstanceDescriptorFromJSON(json: any): InstanceDescriptor {
    return InstanceDescriptorFromJSONTyped(json, false);
}

export function InstanceDescriptorFromJSONTyped(json: any, ignoreDiscriminator: boolean): InstanceDescriptor {
    if (json == null) {
        return json;
    }
    return {

        'activeSlots': json['activeSlots'] == null ? undefined : json['activeSlots'],
        'agentId': json['agentId'] == null ? undefined : json['agentId'],
        'capacity': json['capacity'] == null ? undefined : json['capacity'],
        'category': json['category'] == null ? undefined : json['category'],
        'endpoint': json['endpoint'] == null ? undefined : json['endpoint'],
        'gauges': json['gauges'] == null ? undefined : json['gauges'],
        'healthy': json['healthy'] == null ? undefined : json['healthy'],
        'lastProbeDetail': json['lastProbeDetail'] == null ? undefined : json['lastProbeDetail'],
        'lastProbedAt': json['lastProbedAt'] == null ? undefined : (new Date(json['lastProbedAt'])),
        'managementUrl': json['managementUrl'] == null ? undefined : json['managementUrl'],
        'name': json['name'] == null ? undefined : json['name'],
        'site': json['site'] == null ? undefined : json['site'],
        'tenantId': json['tenantId'] == null ? undefined : json['tenantId'],
        'version': json['version'] == null ? undefined : json['version'],
    };
}

export function InstanceDescriptorToJSON(json: any): InstanceDescriptor {
    return InstanceDescriptorToJSONTyped(json, false);
}

export function InstanceDescriptorToJSONTyped(value?: InstanceDescriptor | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'activeSlots': value['activeSlots'],
        'agentId': value['agentId'],
        'capacity': value['capacity'],
        'category': value['category'],
        'endpoint': value['endpoint'],
        'gauges': value['gauges'],
        'healthy': value['healthy'],
        'lastProbeDetail': value['lastProbeDetail'],
        'lastProbedAt': value['lastProbedAt'] == null ? value['lastProbedAt'] : value['lastProbedAt'].toISOString(),
        'managementUrl': value['managementUrl'],
        'name': value['name'],
        'site': value['site'],
        'tenantId': value['tenantId'],
        'version': value['version'],
    };
}
