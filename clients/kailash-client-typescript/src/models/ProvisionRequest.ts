/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';
import type { SeedSpec } from './SeedSpec';
import {
    SeedSpecFromJSON,
    SeedSpecFromJSONTyped,
    SeedSpecToJSON,
    SeedSpecToJSONTyped,
} from './SeedSpec';

export interface ProvisionRequest {

    spec?: SeedSpec;
}

export function instanceOfProvisionRequest(value: object): value is ProvisionRequest {
    return true;
}

export function ProvisionRequestFromJSON(json: any): ProvisionRequest {
    return ProvisionRequestFromJSONTyped(json, false);
}

export function ProvisionRequestFromJSONTyped(json: any, ignoreDiscriminator: boolean): ProvisionRequest {
    if (json == null) {
        return json;
    }
    return {

        'spec': json['spec'] == null ? undefined : SeedSpecFromJSON(json['spec']),
    };
}

export function ProvisionRequestToJSON(json: any): ProvisionRequest {
    return ProvisionRequestToJSONTyped(json, false);
}

export function ProvisionRequestToJSONTyped(value?: ProvisionRequest | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'spec': SeedSpecToJSON(value['spec']),
    };
}
