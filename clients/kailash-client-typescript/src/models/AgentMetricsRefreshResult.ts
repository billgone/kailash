/* tslint:disable */
/* eslint-disable */

import { mapValues } from '../runtime';

export interface AgentMetricsRefreshResult {

    agentId?: string;

    elapsedMs?: number;

    familyCount?: number;

    outcome?: string;

    reason?: string;
}

export function instanceOfAgentMetricsRefreshResult(value: object): value is AgentMetricsRefreshResult {
    return true;
}

export function AgentMetricsRefreshResultFromJSON(json: any): AgentMetricsRefreshResult {
    return AgentMetricsRefreshResultFromJSONTyped(json, false);
}

export function AgentMetricsRefreshResultFromJSONTyped(json: any, ignoreDiscriminator: boolean): AgentMetricsRefreshResult {
    if (json == null) {
        return json;
    }
    return {

        'agentId': json['agentId'] == null ? undefined : json['agentId'],
        'elapsedMs': json['elapsedMs'] == null ? undefined : json['elapsedMs'],
        'familyCount': json['familyCount'] == null ? undefined : json['familyCount'],
        'outcome': json['outcome'] == null ? undefined : json['outcome'],
        'reason': json['reason'] == null ? undefined : json['reason'],
    };
}

export function AgentMetricsRefreshResultToJSON(json: any): AgentMetricsRefreshResult {
    return AgentMetricsRefreshResultToJSONTyped(json, false);
}

export function AgentMetricsRefreshResultToJSONTyped(value?: AgentMetricsRefreshResult | null, ignoreDiscriminator: boolean = false): any {
    if (value == null) {
        return value;
    }

    return {

        'agentId': value['agentId'],
        'elapsedMs': value['elapsedMs'],
        'familyCount': value['familyCount'],
        'outcome': value['outcome'],
        'reason': value['reason'],
    };
}
