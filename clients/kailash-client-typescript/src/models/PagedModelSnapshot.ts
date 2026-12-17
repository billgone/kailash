/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';
import type { PageMetadata } from './PageMetadata';
import {
    PageMetadataFromJSON,
    PageMetadataFromJSONTyped,
    PageMetadataToJSON,
    PageMetadataToJSONTyped,
} from './PageMetadata';
import type { Snapshot } from './Snapshot';
import {
    SnapshotFromJSON,
    SnapshotFromJSONTyped,
    SnapshotToJSON,
    SnapshotToJSONTyped,
} from './Snapshot';

export interface PagedModelSnapshot {

    content?: Array<Snapshot>;

    page?: PageMetadata;
}

export function instanceOfPagedModelSnapshot(value: object): value is PagedModelSnapshot {
    return true;
}

export function PagedModelSnapshotFromJSON(json: any): PagedModelSnapshot {
    return PagedModelSnapshotFromJSONTyped(json, false);
}

export function PagedModelSnapshotFromJSONTyped(json: any, ignoreDiscriminator: boolean): PagedModelSnapshot {
    if (json == null) {
        return json;
    }
    return {

        'content': json['content'] == null ? undefined : ((json['content'] as Array<any>).map(SnapshotFromJSON)),
        'page': json['page'] == null ? undefined : PageMetadataFromJSON(json['page']),
    };
}

export function PagedModelSnapshotToJSON(json: any): PagedModelSnapshot {
    return PagedModelSnapshotToJSONTyped(json, false);
}

export function PagedModelSnapshotToJSONTyped(value?: PagedModelSnapshot | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'content': value['content'] == null ? undefined : ((value['content'] as Array<any>).map(SnapshotToJSON)),
        'page': PageMetadataToJSON(value['page']),
    };
}
