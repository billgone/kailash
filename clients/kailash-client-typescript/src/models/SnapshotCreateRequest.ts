/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface SnapshotCreateRequest {

    autoDeleteOnRelease?: boolean;
}

export function instanceOfSnapshotCreateRequest(value: object): value is SnapshotCreateRequest {
    return true;
}

export function SnapshotCreateRequestFromJSON(json: any): SnapshotCreateRequest {
    return SnapshotCreateRequestFromJSONTyped(json, false);
}

export function SnapshotCreateRequestFromJSONTyped(json: any, ignoreDiscriminator: boolean): SnapshotCreateRequest {
    if (json == null) {
        return json;
    }
    return {

        'autoDeleteOnRelease': json['autoDeleteOnRelease'] == null ? undefined : json['autoDeleteOnRelease'],
    };
}

export function SnapshotCreateRequestToJSON(json: any): SnapshotCreateRequest {
    return SnapshotCreateRequestToJSONTyped(json, false);
}

export function SnapshotCreateRequestToJSONTyped(value?: SnapshotCreateRequest | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'autoDeleteOnRelease': value['autoDeleteOnRelease'],
    };
}
