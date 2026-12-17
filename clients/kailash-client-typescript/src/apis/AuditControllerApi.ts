/* tslint:disable */
/* eslint-disable */

import * as runtime from '../runtime';
import {
    type AuditEventPage,
    AuditEventPageFromJSON,
    AuditEventPageToJSON,
} from '../models/AuditEventPage';
import {
    type AuditEventView,
    AuditEventViewFromJSON,
    AuditEventViewToJSON,
} from '../models/AuditEventView';
import {
    type AuditStatsResult,
    AuditStatsResultFromJSON,
    AuditStatsResultToJSON,
} from '../models/AuditStatsResult';

export interface AuditEventsRequest {
    slotId?: string;
    callerApp?: string;
    callerRun?: string;
    category?: string;
    operator?: string;
    eventType?: string;
    outcome?: string;
    triggerSource?: string;
    from?: Date;
    to?: Date;
    page?: number;
    size?: number;
    sort?: string;
}

export interface AuditEventsExportRequest {
    slotId?: string;
    callerApp?: string;
    callerRun?: string;
    category?: string;
    operator?: string;
    eventType?: string;
    outcome?: string;
    triggerSource?: string;
    from?: Date;
    to?: Date;
}

export interface AuditPurgeRequest {
    before?: Date;
}

export interface AuditSlotHistoryRequest {
    slotId: string;
}

export interface AuditStatsRequest {
    groupBy?: string;
    from?: Date;
    to?: Date;
    granularity?: AuditStatsGranularityEnum;
}

export class AuditControllerApi extends runtime.BaseAPI {

    async auditEventsRequestOpts(requestParameters: AuditEventsRequest): Promise<runtime.RequestOpts> {
        const queryParameters: any = {};

        if (requestParameters['slotId'] != null) {
            queryParameters['slotId'] = requestParameters['slotId'];
        }

        if (requestParameters['callerApp'] != null) {
            queryParameters['callerApp'] = requestParameters['callerApp'];
        }

        if (requestParameters['callerRun'] != null) {
            queryParameters['callerRun'] = requestParameters['callerRun'];
        }

        if (requestParameters['category'] != null) {
            queryParameters['category'] = requestParameters['category'];
        }

        if (requestParameters['operator'] != null) {
            queryParameters['operator'] = requestParameters['operator'];
        }

        if (requestParameters['eventType'] != null) {
            queryParameters['eventType'] = requestParameters['eventType'];
        }

        if (requestParameters['outcome'] != null) {
            queryParameters['outcome'] = requestParameters['outcome'];
        }

        if (requestParameters['triggerSource'] != null) {
            queryParameters['triggerSource'] = requestParameters['triggerSource'];
        }

        if (requestParameters['from'] != null) {
            queryParameters['from'] = (requestParameters['from'] as any).toISOString();
        }

        if (requestParameters['to'] != null) {
            queryParameters['to'] = (requestParameters['to'] as any).toISOString();
        }

        if (requestParameters['page'] != null) {
            queryParameters['page'] = requestParameters['page'];
        }

        if (requestParameters['size'] != null) {
            queryParameters['size'] = requestParameters['size'];
        }

        if (requestParameters['sort'] != null) {
            queryParameters['sort'] = requestParameters['sort'];
        }

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/audit/events`;

        return {
            path: urlPath,
            method: 'GET',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async auditEventsRaw(requestParameters: AuditEventsRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<AuditEventPage>> {
        const requestOptions = await this.auditEventsRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.JSONApiResponse(response, (jsonValue) => AuditEventPageFromJSON(jsonValue));
    }

    async auditEvents(requestParameters: AuditEventsRequest = {}, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<AuditEventPage> {
        const response = await this.auditEventsRaw(requestParameters, initOverrides);
        return await response.value();
    }

    async auditEventsExportRequestOpts(requestParameters: AuditEventsExportRequest): Promise<runtime.RequestOpts> {
        const queryParameters: any = {};

        if (requestParameters['slotId'] != null) {
            queryParameters['slotId'] = requestParameters['slotId'];
        }

        if (requestParameters['callerApp'] != null) {
            queryParameters['callerApp'] = requestParameters['callerApp'];
        }

        if (requestParameters['callerRun'] != null) {
            queryParameters['callerRun'] = requestParameters['callerRun'];
        }

        if (requestParameters['category'] != null) {
            queryParameters['category'] = requestParameters['category'];
        }

        if (requestParameters['operator'] != null) {
            queryParameters['operator'] = requestParameters['operator'];
        }

        if (requestParameters['eventType'] != null) {
            queryParameters['eventType'] = requestParameters['eventType'];
        }

        if (requestParameters['outcome'] != null) {
            queryParameters['outcome'] = requestParameters['outcome'];
        }

        if (requestParameters['triggerSource'] != null) {
            queryParameters['triggerSource'] = requestParameters['triggerSource'];
        }

        if (requestParameters['from'] != null) {
            queryParameters['from'] = (requestParameters['from'] as any).toISOString();
        }

        if (requestParameters['to'] != null) {
            queryParameters['to'] = (requestParameters['to'] as any).toISOString();
        }

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/audit/events/export`;

        return {
            path: urlPath,
            method: 'GET',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async auditEventsExportRaw(requestParameters: AuditEventsExportRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<ReadableStream<Uint8Array>>> {
        const requestOptions = await this.auditEventsExportRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.StreamApiResponse(response);
    }

    async auditEventsExport(requestParameters: AuditEventsExportRequest = {}, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<ReadableStream<Uint8Array>> {
        const response = await this.auditEventsExportRaw(requestParameters, initOverrides);
        return await response.value();
    }

    async auditPurgeRequestOpts(requestParameters: AuditPurgeRequest): Promise<runtime.RequestOpts> {
        const queryParameters: any = {};

        if (requestParameters['before'] != null) {
            queryParameters['before'] = (requestParameters['before'] as any).toISOString();
        }

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/audit/events`;

        return {
            path: urlPath,
            method: 'DELETE',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async auditPurgeRaw(requestParameters: AuditPurgeRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<number>> {
        const requestOptions = await this.auditPurgeRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        if (this.isJsonMime(response.headers.get('content-type'))) {
            return new runtime.JSONApiResponse<number>(response);
        } else {
            return new runtime.TextApiResponse(response) as any;
        }
    }

    async auditPurge(requestParameters: AuditPurgeRequest = {}, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<number> {
        const response = await this.auditPurgeRaw(requestParameters, initOverrides);
        return await response.value();
    }

    async auditSlotHistoryRequestOpts(requestParameters: AuditSlotHistoryRequest): Promise<runtime.RequestOpts> {
        if (requestParameters['slotId'] == null) {
            throw new runtime.RequiredError(
                'slotId',
                'Required parameter "slotId" was null or undefined when calling auditSlotHistory().'
            );
        }

        const queryParameters: any = {};

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/slots/{slotId}/history`;
        urlPath = urlPath.replace('{slotId}', encodeURIComponent(String(requestParameters['slotId'])));

        return {
            path: urlPath,
            method: 'GET',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async auditSlotHistoryRaw(requestParameters: AuditSlotHistoryRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<Array<AuditEventView>>> {
        const requestOptions = await this.auditSlotHistoryRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.JSONApiResponse(response, (jsonValue) => jsonValue.map(AuditEventViewFromJSON));
    }

    async auditSlotHistory(requestParameters: AuditSlotHistoryRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<Array<AuditEventView>> {
        const response = await this.auditSlotHistoryRaw(requestParameters, initOverrides);
        return await response.value();
    }

    async auditStatsRequestOpts(requestParameters: AuditStatsRequest): Promise<runtime.RequestOpts> {
        const queryParameters: any = {};

        if (requestParameters['groupBy'] != null) {
            queryParameters['groupBy'] = requestParameters['groupBy'];
        }

        if (requestParameters['from'] != null) {
            queryParameters['from'] = (requestParameters['from'] as any).toISOString();
        }

        if (requestParameters['to'] != null) {
            queryParameters['to'] = (requestParameters['to'] as any).toISOString();
        }

        if (requestParameters['granularity'] != null) {
            queryParameters['granularity'] = requestParameters['granularity'];
        }

        const headerParameters: runtime.HTTPHeaders = {};

        let urlPath = `/api/audit/stats`;

        return {
            path: urlPath,
            method: 'GET',
            headers: headerParameters,
            query: queryParameters,
        };
    }

    async auditStatsRaw(requestParameters: AuditStatsRequest, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<runtime.ApiResponse<AuditStatsResult>> {
        const requestOptions = await this.auditStatsRequestOpts(requestParameters);
        const response = await this.request(requestOptions, initOverrides);

        return new runtime.JSONApiResponse(response, (jsonValue) => AuditStatsResultFromJSON(jsonValue));
    }

    async auditStats(requestParameters: AuditStatsRequest = {}, initOverrides?: RequestInit | runtime.InitOverrideFunction): Promise<AuditStatsResult> {
        const response = await this.auditStatsRaw(requestParameters, initOverrides);
        return await response.value();
    }

}

export const AuditStatsGranularityEnum = {
    Hour: 'HOUR',
    Day: 'DAY'
} as const;
export type AuditStatsGranularityEnum = typeof AuditStatsGranularityEnum[keyof typeof AuditStatsGranularityEnum];
