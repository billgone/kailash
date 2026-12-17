package kailashclient

import (
	"bytes"
	"context"
	"io"
	"net/http"
	"net/url"
	"strings"
	"time"
)

type AuditControllerAPIService service

type ApiAuditEventsRequest struct {
	ctx           context.Context
	ApiService    *AuditControllerAPIService
	slotId        *string
	callerApp     *string
	callerRun     *string
	category      *string
	operator      *string
	eventType     *string
	outcome       *string
	triggerSource *string
	from          *time.Time
	to            *time.Time
	page          *int32
	size          *int32
	sort          *string
}

func (r ApiAuditEventsRequest) SlotId(slotId string) ApiAuditEventsRequest {
	r.slotId = &slotId
	return r
}

func (r ApiAuditEventsRequest) CallerApp(callerApp string) ApiAuditEventsRequest {
	r.callerApp = &callerApp
	return r
}

func (r ApiAuditEventsRequest) CallerRun(callerRun string) ApiAuditEventsRequest {
	r.callerRun = &callerRun
	return r
}

func (r ApiAuditEventsRequest) Category(category string) ApiAuditEventsRequest {
	r.category = &category
	return r
}

func (r ApiAuditEventsRequest) Operator(operator string) ApiAuditEventsRequest {
	r.operator = &operator
	return r
}

func (r ApiAuditEventsRequest) EventType(eventType string) ApiAuditEventsRequest {
	r.eventType = &eventType
	return r
}

func (r ApiAuditEventsRequest) Outcome(outcome string) ApiAuditEventsRequest {
	r.outcome = &outcome
	return r
}

func (r ApiAuditEventsRequest) TriggerSource(triggerSource string) ApiAuditEventsRequest {
	r.triggerSource = &triggerSource
	return r
}

func (r ApiAuditEventsRequest) From(from time.Time) ApiAuditEventsRequest {
	r.from = &from
	return r
}

func (r ApiAuditEventsRequest) To(to time.Time) ApiAuditEventsRequest {
	r.to = &to
	return r
}

func (r ApiAuditEventsRequest) Page(page int32) ApiAuditEventsRequest {
	r.page = &page
	return r
}

func (r ApiAuditEventsRequest) Size(size int32) ApiAuditEventsRequest {
	r.size = &size
	return r
}

func (r ApiAuditEventsRequest) Sort(sort string) ApiAuditEventsRequest {
	r.sort = &sort
	return r
}

func (r ApiAuditEventsRequest) Execute() (*AuditEventPage, *http.Response, error) {
	return r.ApiService.AuditEventsExecute(r)
}

func (a *AuditControllerAPIService) AuditEvents(ctx context.Context) ApiAuditEventsRequest {
	return ApiAuditEventsRequest{
		ApiService: a,
		ctx:        ctx,
	}
}

func (a *AuditControllerAPIService) AuditEventsExecute(r ApiAuditEventsRequest) (*AuditEventPage, *http.Response, error) {
	var (
		localVarHTTPMethod  = http.MethodGet
		localVarPostBody    interface{}
		formFiles           []formFile
		localVarReturnValue *AuditEventPage
	)

	localBasePath, err := a.client.cfg.ServerURLWithContext(r.ctx, "AuditControllerAPIService.AuditEvents")
	if err != nil {
		return localVarReturnValue, nil, &GenericOpenAPIError{error: err.Error()}
	}

	localVarPath := localBasePath + "/api/audit/events"

	localVarHeaderParams := make(map[string]string)
	localVarQueryParams := url.Values{}
	localVarFormParams := url.Values{}

	if r.slotId != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "slotId", r.slotId, "form", "")
	}
	if r.callerApp != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "callerApp", r.callerApp, "form", "")
	}
	if r.callerRun != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "callerRun", r.callerRun, "form", "")
	}
	if r.category != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "category", r.category, "form", "")
	}
	if r.operator != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "operator", r.operator, "form", "")
	}
	if r.eventType != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "eventType", r.eventType, "form", "")
	}
	if r.outcome != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "outcome", r.outcome, "form", "")
	}
	if r.triggerSource != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "triggerSource", r.triggerSource, "form", "")
	}
	if r.from != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "from", r.from, "form", "")
	}
	if r.to != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "to", r.to, "form", "")
	}
	if r.page != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "page", r.page, "form", "")
	} else {
		var defaultValue int32 = 0
		parameterAddToHeaderOrQuery(localVarQueryParams, "page", defaultValue, "form", "")
		r.page = &defaultValue
	}
	if r.size != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "size", r.size, "form", "")
	} else {
		var defaultValue int32 = 50
		parameterAddToHeaderOrQuery(localVarQueryParams, "size", defaultValue, "form", "")
		r.size = &defaultValue
	}
	if r.sort != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "sort", r.sort, "form", "")
	}

	localVarHTTPContentTypes := []string{}

	localVarHTTPContentType := selectHeaderContentType(localVarHTTPContentTypes)
	if localVarHTTPContentType != "" {
		localVarHeaderParams["Content-Type"] = localVarHTTPContentType
	}

	localVarHTTPHeaderAccepts := []string{"*/*"}

	localVarHTTPHeaderAccept := selectHeaderAccept(localVarHTTPHeaderAccepts)
	if localVarHTTPHeaderAccept != "" {
		localVarHeaderParams["Accept"] = localVarHTTPHeaderAccept
	}
	req, err := a.client.prepareRequest(r.ctx, localVarPath, localVarHTTPMethod, localVarPostBody, localVarHeaderParams, localVarQueryParams, localVarFormParams, formFiles)
	if err != nil {
		return localVarReturnValue, nil, err
	}

	localVarHTTPResponse, err := a.client.callAPI(req)
	if err != nil || localVarHTTPResponse == nil {
		return localVarReturnValue, localVarHTTPResponse, err
	}

	localVarBody, err := io.ReadAll(localVarHTTPResponse.Body)
	localVarHTTPResponse.Body.Close()
	localVarHTTPResponse.Body = io.NopCloser(bytes.NewBuffer(localVarBody))
	if err != nil {
		return localVarReturnValue, localVarHTTPResponse, err
	}

	if localVarHTTPResponse.StatusCode >= 300 {
		newErr := &GenericOpenAPIError{
			body:  localVarBody,
			error: localVarHTTPResponse.Status,
		}
		return localVarReturnValue, localVarHTTPResponse, newErr
	}

	err = a.client.decode(&localVarReturnValue, localVarBody, localVarHTTPResponse.Header.Get("Content-Type"))
	if err != nil {
		newErr := &GenericOpenAPIError{
			body:  localVarBody,
			error: err.Error(),
		}
		return localVarReturnValue, localVarHTTPResponse, newErr
	}

	return localVarReturnValue, localVarHTTPResponse, nil
}

type ApiAuditEventsExportRequest struct {
	ctx           context.Context
	ApiService    *AuditControllerAPIService
	slotId        *string
	callerApp     *string
	callerRun     *string
	category      *string
	operator      *string
	eventType     *string
	outcome       *string
	triggerSource *string
	from          *time.Time
	to            *time.Time
}

func (r ApiAuditEventsExportRequest) SlotId(slotId string) ApiAuditEventsExportRequest {
	r.slotId = &slotId
	return r
}

func (r ApiAuditEventsExportRequest) CallerApp(callerApp string) ApiAuditEventsExportRequest {
	r.callerApp = &callerApp
	return r
}

func (r ApiAuditEventsExportRequest) CallerRun(callerRun string) ApiAuditEventsExportRequest {
	r.callerRun = &callerRun
	return r
}

func (r ApiAuditEventsExportRequest) Category(category string) ApiAuditEventsExportRequest {
	r.category = &category
	return r
}

func (r ApiAuditEventsExportRequest) Operator(operator string) ApiAuditEventsExportRequest {
	r.operator = &operator
	return r
}

func (r ApiAuditEventsExportRequest) EventType(eventType string) ApiAuditEventsExportRequest {
	r.eventType = &eventType
	return r
}

func (r ApiAuditEventsExportRequest) Outcome(outcome string) ApiAuditEventsExportRequest {
	r.outcome = &outcome
	return r
}

func (r ApiAuditEventsExportRequest) TriggerSource(triggerSource string) ApiAuditEventsExportRequest {
	r.triggerSource = &triggerSource
	return r
}

func (r ApiAuditEventsExportRequest) From(from time.Time) ApiAuditEventsExportRequest {
	r.from = &from
	return r
}

func (r ApiAuditEventsExportRequest) To(to time.Time) ApiAuditEventsExportRequest {
	r.to = &to
	return r
}

func (r ApiAuditEventsExportRequest) Execute() (io.ReadCloser, *http.Response, error) {
	return r.ApiService.AuditEventsExportExecute(r)
}

func (a *AuditControllerAPIService) AuditEventsExport(ctx context.Context) ApiAuditEventsExportRequest {
	return ApiAuditEventsExportRequest{
		ApiService: a,
		ctx:        ctx,
	}
}

func (a *AuditControllerAPIService) AuditEventsExportExecute(r ApiAuditEventsExportRequest) (io.ReadCloser, *http.Response, error) {
	var (
		localVarHTTPMethod  = http.MethodGet
		localVarPostBody    interface{}
		formFiles           []formFile
		localVarReturnValue io.ReadCloser
	)

	localBasePath, err := a.client.cfg.ServerURLWithContext(r.ctx, "AuditControllerAPIService.AuditEventsExport")
	if err != nil {
		return localVarReturnValue, nil, &GenericOpenAPIError{error: err.Error()}
	}

	localVarPath := localBasePath + "/api/audit/events/export"

	localVarHeaderParams := make(map[string]string)
	localVarQueryParams := url.Values{}
	localVarFormParams := url.Values{}

	if r.slotId != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "slotId", r.slotId, "form", "")
	}
	if r.callerApp != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "callerApp", r.callerApp, "form", "")
	}
	if r.callerRun != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "callerRun", r.callerRun, "form", "")
	}
	if r.category != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "category", r.category, "form", "")
	}
	if r.operator != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "operator", r.operator, "form", "")
	}
	if r.eventType != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "eventType", r.eventType, "form", "")
	}
	if r.outcome != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "outcome", r.outcome, "form", "")
	}
	if r.triggerSource != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "triggerSource", r.triggerSource, "form", "")
	}
	if r.from != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "from", r.from, "form", "")
	}
	if r.to != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "to", r.to, "form", "")
	}

	localVarHTTPContentTypes := []string{}

	localVarHTTPContentType := selectHeaderContentType(localVarHTTPContentTypes)
	if localVarHTTPContentType != "" {
		localVarHeaderParams["Content-Type"] = localVarHTTPContentType
	}

	localVarHTTPHeaderAccepts := []string{"application/x-ndjson"}

	localVarHTTPHeaderAccept := selectHeaderAccept(localVarHTTPHeaderAccepts)
	if localVarHTTPHeaderAccept != "" {
		localVarHeaderParams["Accept"] = localVarHTTPHeaderAccept
	}
	req, err := a.client.prepareRequest(r.ctx, localVarPath, localVarHTTPMethod, localVarPostBody, localVarHeaderParams, localVarQueryParams, localVarFormParams, formFiles)
	if err != nil {
		return localVarReturnValue, nil, err
	}

	localVarHTTPResponse, err := a.client.callAPI(req)
	if err != nil || localVarHTTPResponse == nil {
		return localVarReturnValue, localVarHTTPResponse, err
	}

	var localVarBody []byte
	if localVarHTTPResponse.StatusCode >= 300 {
		localVarBody, err = io.ReadAll(localVarHTTPResponse.Body)
		localVarHTTPResponse.Body.Close()
		localVarHTTPResponse.Body = io.NopCloser(bytes.NewBuffer(localVarBody))
		if err != nil {
			return localVarReturnValue, localVarHTTPResponse, err
		}
	}

	if localVarHTTPResponse.StatusCode >= 300 {
		newErr := &GenericOpenAPIError{
			body:  localVarBody,
			error: localVarHTTPResponse.Status,
		}
		return localVarReturnValue, localVarHTTPResponse, newErr
	}

	return localVarHTTPResponse.Body, localVarHTTPResponse, nil
}

type ApiAuditPurgeRequest struct {
	ctx        context.Context
	ApiService *AuditControllerAPIService
	before     *time.Time
}

func (r ApiAuditPurgeRequest) Before(before time.Time) ApiAuditPurgeRequest {
	r.before = &before
	return r
}

func (r ApiAuditPurgeRequest) Execute() (int64, *http.Response, error) {
	return r.ApiService.AuditPurgeExecute(r)
}

func (a *AuditControllerAPIService) AuditPurge(ctx context.Context) ApiAuditPurgeRequest {
	return ApiAuditPurgeRequest{
		ApiService: a,
		ctx:        ctx,
	}
}

func (a *AuditControllerAPIService) AuditPurgeExecute(r ApiAuditPurgeRequest) (int64, *http.Response, error) {
	var (
		localVarHTTPMethod  = http.MethodDelete
		localVarPostBody    interface{}
		formFiles           []formFile
		localVarReturnValue int64
	)

	localBasePath, err := a.client.cfg.ServerURLWithContext(r.ctx, "AuditControllerAPIService.AuditPurge")
	if err != nil {
		return localVarReturnValue, nil, &GenericOpenAPIError{error: err.Error()}
	}

	localVarPath := localBasePath + "/api/audit/events"

	localVarHeaderParams := make(map[string]string)
	localVarQueryParams := url.Values{}
	localVarFormParams := url.Values{}

	if r.before != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "before", r.before, "form", "")
	}

	localVarHTTPContentTypes := []string{}

	localVarHTTPContentType := selectHeaderContentType(localVarHTTPContentTypes)
	if localVarHTTPContentType != "" {
		localVarHeaderParams["Content-Type"] = localVarHTTPContentType
	}

	localVarHTTPHeaderAccepts := []string{"*/*"}

	localVarHTTPHeaderAccept := selectHeaderAccept(localVarHTTPHeaderAccepts)
	if localVarHTTPHeaderAccept != "" {
		localVarHeaderParams["Accept"] = localVarHTTPHeaderAccept
	}
	req, err := a.client.prepareRequest(r.ctx, localVarPath, localVarHTTPMethod, localVarPostBody, localVarHeaderParams, localVarQueryParams, localVarFormParams, formFiles)
	if err != nil {
		return localVarReturnValue, nil, err
	}

	localVarHTTPResponse, err := a.client.callAPI(req)
	if err != nil || localVarHTTPResponse == nil {
		return localVarReturnValue, localVarHTTPResponse, err
	}

	localVarBody, err := io.ReadAll(localVarHTTPResponse.Body)
	localVarHTTPResponse.Body.Close()
	localVarHTTPResponse.Body = io.NopCloser(bytes.NewBuffer(localVarBody))
	if err != nil {
		return localVarReturnValue, localVarHTTPResponse, err
	}

	if localVarHTTPResponse.StatusCode >= 300 {
		newErr := &GenericOpenAPIError{
			body:  localVarBody,
			error: localVarHTTPResponse.Status,
		}
		return localVarReturnValue, localVarHTTPResponse, newErr
	}

	err = a.client.decode(&localVarReturnValue, localVarBody, localVarHTTPResponse.Header.Get("Content-Type"))
	if err != nil {
		newErr := &GenericOpenAPIError{
			body:  localVarBody,
			error: err.Error(),
		}
		return localVarReturnValue, localVarHTTPResponse, newErr
	}

	return localVarReturnValue, localVarHTTPResponse, nil
}

type ApiAuditSlotHistoryRequest struct {
	ctx        context.Context
	ApiService *AuditControllerAPIService
	slotId     string
}

func (r ApiAuditSlotHistoryRequest) Execute() ([]AuditEventView, *http.Response, error) {
	return r.ApiService.AuditSlotHistoryExecute(r)
}

func (a *AuditControllerAPIService) AuditSlotHistory(ctx context.Context, slotId string) ApiAuditSlotHistoryRequest {
	return ApiAuditSlotHistoryRequest{
		ApiService: a,
		ctx:        ctx,
		slotId:     slotId,
	}
}

func (a *AuditControllerAPIService) AuditSlotHistoryExecute(r ApiAuditSlotHistoryRequest) ([]AuditEventView, *http.Response, error) {
	var (
		localVarHTTPMethod  = http.MethodGet
		localVarPostBody    interface{}
		formFiles           []formFile
		localVarReturnValue []AuditEventView
	)

	localBasePath, err := a.client.cfg.ServerURLWithContext(r.ctx, "AuditControllerAPIService.AuditSlotHistory")
	if err != nil {
		return localVarReturnValue, nil, &GenericOpenAPIError{error: err.Error()}
	}

	localVarPath := localBasePath + "/api/slots/{slotId}/history"
	localVarPath = strings.Replace(localVarPath, "{"+"slotId"+"}", url.PathEscape(parameterValueToString(r.slotId, "slotId")), -1)

	localVarHeaderParams := make(map[string]string)
	localVarQueryParams := url.Values{}
	localVarFormParams := url.Values{}

	localVarHTTPContentTypes := []string{}

	localVarHTTPContentType := selectHeaderContentType(localVarHTTPContentTypes)
	if localVarHTTPContentType != "" {
		localVarHeaderParams["Content-Type"] = localVarHTTPContentType
	}

	localVarHTTPHeaderAccepts := []string{"*/*"}

	localVarHTTPHeaderAccept := selectHeaderAccept(localVarHTTPHeaderAccepts)
	if localVarHTTPHeaderAccept != "" {
		localVarHeaderParams["Accept"] = localVarHTTPHeaderAccept
	}
	req, err := a.client.prepareRequest(r.ctx, localVarPath, localVarHTTPMethod, localVarPostBody, localVarHeaderParams, localVarQueryParams, localVarFormParams, formFiles)
	if err != nil {
		return localVarReturnValue, nil, err
	}

	localVarHTTPResponse, err := a.client.callAPI(req)
	if err != nil || localVarHTTPResponse == nil {
		return localVarReturnValue, localVarHTTPResponse, err
	}

	localVarBody, err := io.ReadAll(localVarHTTPResponse.Body)
	localVarHTTPResponse.Body.Close()
	localVarHTTPResponse.Body = io.NopCloser(bytes.NewBuffer(localVarBody))
	if err != nil {
		return localVarReturnValue, localVarHTTPResponse, err
	}

	if localVarHTTPResponse.StatusCode >= 300 {
		newErr := &GenericOpenAPIError{
			body:  localVarBody,
			error: localVarHTTPResponse.Status,
		}
		return localVarReturnValue, localVarHTTPResponse, newErr
	}

	err = a.client.decode(&localVarReturnValue, localVarBody, localVarHTTPResponse.Header.Get("Content-Type"))
	if err != nil {
		newErr := &GenericOpenAPIError{
			body:  localVarBody,
			error: err.Error(),
		}
		return localVarReturnValue, localVarHTTPResponse, newErr
	}

	return localVarReturnValue, localVarHTTPResponse, nil
}

type ApiAuditStatsRequest struct {
	ctx         context.Context
	ApiService  *AuditControllerAPIService
	groupBy     *string
	from        *time.Time
	to          *time.Time
	granularity *string
}

func (r ApiAuditStatsRequest) GroupBy(groupBy string) ApiAuditStatsRequest {
	r.groupBy = &groupBy
	return r
}

func (r ApiAuditStatsRequest) From(from time.Time) ApiAuditStatsRequest {
	r.from = &from
	return r
}

func (r ApiAuditStatsRequest) To(to time.Time) ApiAuditStatsRequest {
	r.to = &to
	return r
}

func (r ApiAuditStatsRequest) Granularity(granularity string) ApiAuditStatsRequest {
	r.granularity = &granularity
	return r
}

func (r ApiAuditStatsRequest) Execute() (*AuditStatsResult, *http.Response, error) {
	return r.ApiService.AuditStatsExecute(r)
}

func (a *AuditControllerAPIService) AuditStats(ctx context.Context) ApiAuditStatsRequest {
	return ApiAuditStatsRequest{
		ApiService: a,
		ctx:        ctx,
	}
}

func (a *AuditControllerAPIService) AuditStatsExecute(r ApiAuditStatsRequest) (*AuditStatsResult, *http.Response, error) {
	var (
		localVarHTTPMethod  = http.MethodGet
		localVarPostBody    interface{}
		formFiles           []formFile
		localVarReturnValue *AuditStatsResult
	)

	localBasePath, err := a.client.cfg.ServerURLWithContext(r.ctx, "AuditControllerAPIService.AuditStats")
	if err != nil {
		return localVarReturnValue, nil, &GenericOpenAPIError{error: err.Error()}
	}

	localVarPath := localBasePath + "/api/audit/stats"

	localVarHeaderParams := make(map[string]string)
	localVarQueryParams := url.Values{}
	localVarFormParams := url.Values{}

	if r.groupBy != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "groupBy", r.groupBy, "form", "")
	}
	if r.from != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "from", r.from, "form", "")
	}
	if r.to != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "to", r.to, "form", "")
	}
	if r.granularity != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "granularity", r.granularity, "form", "")
	}

	localVarHTTPContentTypes := []string{}

	localVarHTTPContentType := selectHeaderContentType(localVarHTTPContentTypes)
	if localVarHTTPContentType != "" {
		localVarHeaderParams["Content-Type"] = localVarHTTPContentType
	}

	localVarHTTPHeaderAccepts := []string{"*/*"}

	localVarHTTPHeaderAccept := selectHeaderAccept(localVarHTTPHeaderAccepts)
	if localVarHTTPHeaderAccept != "" {
		localVarHeaderParams["Accept"] = localVarHTTPHeaderAccept
	}
	req, err := a.client.prepareRequest(r.ctx, localVarPath, localVarHTTPMethod, localVarPostBody, localVarHeaderParams, localVarQueryParams, localVarFormParams, formFiles)
	if err != nil {
		return localVarReturnValue, nil, err
	}

	localVarHTTPResponse, err := a.client.callAPI(req)
	if err != nil || localVarHTTPResponse == nil {
		return localVarReturnValue, localVarHTTPResponse, err
	}

	localVarBody, err := io.ReadAll(localVarHTTPResponse.Body)
	localVarHTTPResponse.Body.Close()
	localVarHTTPResponse.Body = io.NopCloser(bytes.NewBuffer(localVarBody))
	if err != nil {
		return localVarReturnValue, localVarHTTPResponse, err
	}

	if localVarHTTPResponse.StatusCode >= 300 {
		newErr := &GenericOpenAPIError{
			body:  localVarBody,
			error: localVarHTTPResponse.Status,
		}
		return localVarReturnValue, localVarHTTPResponse, newErr
	}

	err = a.client.decode(&localVarReturnValue, localVarBody, localVarHTTPResponse.Header.Get("Content-Type"))
	if err != nil {
		newErr := &GenericOpenAPIError{
			body:  localVarBody,
			error: err.Error(),
		}
		return localVarReturnValue, localVarHTTPResponse, newErr
	}

	return localVarReturnValue, localVarHTTPResponse, nil
}
