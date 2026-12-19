/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';
import type { AgentMetricsRefreshResult } from './AgentMetricsRefreshResult';
import {
    AgentMetricsRefreshResultFromJSON,
    AgentMetricsRefreshResultFromJSONTyped,
    AgentMetricsRefreshResultToJSON,
    AgentMetricsRefreshResultToJSONTyped,
} from './AgentMetricsRefreshResult';

export interface AgentMetricsRefreshResponse {

    failed?: number;

    results?: Array<AgentMetricsRefreshResult>;

    skipped?: number;

    succeeded?: number;
}

export function instanceOfAgentMetricsRefreshResponse(value: object): value is AgentMetricsRefreshResponse {
    return true;
}

export function AgentMetricsRefreshResponseFromJSON(json: any): AgentMetricsRefreshResponse {
    return AgentMetricsRefreshResponseFromJSONTyped(json, false);
}

export function AgentMetricsRefreshResponseFromJSONTyped(json: any, ignoreDiscriminator: boolean): AgentMetricsRefreshResponse {
    if (json == null) {
        return json;
    }
    return {

        'failed': json['failed'] == null ? undefined : json['failed'],
        'results': json['results'] == null ? undefined : ((json['results'] as Array<any>).map(AgentMetricsRefreshResultFromJSON)),
        'skipped': json['skipped'] == null ? undefined : json['skipped'],
        'succeeded': json['succeeded'] == null ? undefined : json['succeeded'],
    };
}

export function AgentMetricsRefreshResponseToJSON(json: any): AgentMetricsRefreshResponse {
    return AgentMetricsRefreshResponseToJSONTyped(json, false);
}

export function AgentMetricsRefreshResponseToJSONTyped(value?: AgentMetricsRefreshResponse | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'failed': value['failed'],
        'results': value['results'] == null ? undefined : ((value['results'] as Array<any>).map(AgentMetricsRefreshResultToJSON)),
        'skipped': value['skipped'],
        'succeeded': value['succeeded'],
    };
}
