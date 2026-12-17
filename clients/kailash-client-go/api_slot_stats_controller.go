package kailashclient

import (
	"bytes"
	"context"
	"io"
	"net/http"
	"net/url"
	"reflect"
	"time"
)

type SlotStatsControllerAPIService service

type ApiListHourlyRequest struct {
	ctx        context.Context
	ApiService *SlotStatsControllerAPIService
	category   *[]string
	from       *time.Time
	to         *time.Time
	page       *int32
	size       *int32
	sort       *string
	owner      *string
}

func (r ApiListHourlyRequest) Category(category []string) ApiListHourlyRequest {
	r.category = &category
	return r
}

func (r ApiListHourlyRequest) From(from time.Time) ApiListHourlyRequest {
	r.from = &from
	return r
}

func (r ApiListHourlyRequest) To(to time.Time) ApiListHourlyRequest {
	r.to = &to
	return r
}

func (r ApiListHourlyRequest) Page(page int32) ApiListHourlyRequest {
	r.page = &page
	return r
}

func (r ApiListHourlyRequest) Size(size int32) ApiListHourlyRequest {
	r.size = &size
	return r
}

func (r ApiListHourlyRequest) Sort(sort string) ApiListHourlyRequest {
	r.sort = &sort
	return r
}

func (r ApiListHourlyRequest) Owner(owner string) ApiListHourlyRequest {
	r.owner = &owner
	return r
}

func (r ApiListHourlyRequest) Execute() (*SlotStatsHourlyPage, *http.Response, error) {
	return r.ApiService.ListHourlyExecute(r)
}

func (a *SlotStatsControllerAPIService) ListHourly(ctx context.Context) ApiListHourlyRequest {
	return ApiListHourlyRequest{
		ApiService: a,
		ctx:        ctx,
	}
}

func (a *SlotStatsControllerAPIService) ListHourlyExecute(r ApiListHourlyRequest) (*SlotStatsHourlyPage, *http.Response, error) {
	var (
		localVarHTTPMethod  = http.MethodGet
		localVarPostBody    interface{}
		formFiles           []formFile
		localVarReturnValue *SlotStatsHourlyPage
	)

	localBasePath, err := a.client.cfg.ServerURLWithContext(r.ctx, "SlotStatsControllerAPIService.ListHourly")
	if err != nil {
		return localVarReturnValue, nil, &GenericOpenAPIError{error: err.Error()}
	}

	localVarPath := localBasePath + "/api/slot-stats/hourly"

	localVarHeaderParams := make(map[string]string)
	localVarQueryParams := url.Values{}
	localVarFormParams := url.Values{}

	if r.category != nil {
		t := *r.category
		if reflect.TypeOf(t).Kind() == reflect.Slice {
			s := reflect.ValueOf(t)
			for i := 0; i < s.Len(); i++ {
				parameterAddToHeaderOrQuery(localVarQueryParams, "category", s.Index(i).Interface(), "form", "multi")
			}
		} else {
			parameterAddToHeaderOrQuery(localVarQueryParams, "category", t, "form", "multi")
		}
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
		var defaultValue int32 = 20
		parameterAddToHeaderOrQuery(localVarQueryParams, "size", defaultValue, "form", "")
		r.size = &defaultValue
	}
	if r.sort != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "sort", r.sort, "form", "")
	}
	if r.owner != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "owner", r.owner, "form", "")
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

type ApiListSamplesRequest struct {
	ctx        context.Context
	ApiService *SlotStatsControllerAPIService
	slotId     *string
	category   *[]string
	from       *time.Time
	to         *time.Time
	page       *int32
	size       *int32
	sort       *string
	owner      *string
}

func (r ApiListSamplesRequest) SlotId(slotId string) ApiListSamplesRequest {
	r.slotId = &slotId
	return r
}

func (r ApiListSamplesRequest) Category(category []string) ApiListSamplesRequest {
	r.category = &category
	return r
}

func (r ApiListSamplesRequest) From(from time.Time) ApiListSamplesRequest {
	r.from = &from
	return r
}

func (r ApiListSamplesRequest) To(to time.Time) ApiListSamplesRequest {
	r.to = &to
	return r
}

func (r ApiListSamplesRequest) Page(page int32) ApiListSamplesRequest {
	r.page = &page
	return r
}

func (r ApiListSamplesRequest) Size(size int32) ApiListSamplesRequest {
	r.size = &size
	return r
}

func (r ApiListSamplesRequest) Sort(sort string) ApiListSamplesRequest {
	r.sort = &sort
	return r
}

func (r ApiListSamplesRequest) Owner(owner string) ApiListSamplesRequest {
	r.owner = &owner
	return r
}

func (r ApiListSamplesRequest) Execute() (*SlotStatsSamplePage, *http.Response, error) {
	return r.ApiService.ListSamplesExecute(r)
}

func (a *SlotStatsControllerAPIService) ListSamples(ctx context.Context) ApiListSamplesRequest {
	return ApiListSamplesRequest{
		ApiService: a,
		ctx:        ctx,
	}
}

func (a *SlotStatsControllerAPIService) ListSamplesExecute(r ApiListSamplesRequest) (*SlotStatsSamplePage, *http.Response, error) {
	var (
		localVarHTTPMethod  = http.MethodGet
		localVarPostBody    interface{}
		formFiles           []formFile
		localVarReturnValue *SlotStatsSamplePage
	)

	localBasePath, err := a.client.cfg.ServerURLWithContext(r.ctx, "SlotStatsControllerAPIService.ListSamples")
	if err != nil {
		return localVarReturnValue, nil, &GenericOpenAPIError{error: err.Error()}
	}

	localVarPath := localBasePath + "/api/slot-stats/samples"

	localVarHeaderParams := make(map[string]string)
	localVarQueryParams := url.Values{}
	localVarFormParams := url.Values{}

	if r.slotId != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "slotId", r.slotId, "form", "")
	}
	if r.category != nil {
		t := *r.category
		if reflect.TypeOf(t).Kind() == reflect.Slice {
			s := reflect.ValueOf(t)
			for i := 0; i < s.Len(); i++ {
				parameterAddToHeaderOrQuery(localVarQueryParams, "category", s.Index(i).Interface(), "form", "multi")
			}
		} else {
			parameterAddToHeaderOrQuery(localVarQueryParams, "category", t, "form", "multi")
		}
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
		var defaultValue int32 = 20
		parameterAddToHeaderOrQuery(localVarQueryParams, "size", defaultValue, "form", "")
		r.size = &defaultValue
	}
	if r.sort != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "sort", r.sort, "form", "")
	}
	if r.owner != nil {
		parameterAddToHeaderOrQuery(localVarQueryParams, "owner", r.owner, "form", "")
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
