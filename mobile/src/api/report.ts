import type {
  CreateReportFormInput,
  CreateSupplementFormInput,
  ReportDetailResponse,
  ReportListResponse,
  ReportProgressResponse,
  UploadedReportFile,
} from './report-model'
import { MobileApiError } from './auth'
import { buildApiUrl, buildAuthHeaders, parseApiError } from './auth-model'
import {
  buildCreateReportPayload,
  parseReportDetailResponse,
  parseReportListResponse,
  parseReportProgressResponse,
  parseUploadedReportFile,
} from './report-model'

function getApiBaseUrl(): string | undefined {
  return import.meta.env.VITE_API_BASE_URL || import.meta.env.VITE_SERVER_BASEURL
}

function requestReportJson<T>(options: {
  path: string
  method: 'GET' | 'POST'
  token: string
  data?: Record<string, unknown>
  idempotencyKey?: string
  parser: (raw: unknown) => T
}): Promise<T> {
  const url = buildApiUrl(options.path, getApiBaseUrl())
  const headers = buildAuthHeaders(options.token)
  if (options.idempotencyKey) {
    headers['Idempotency-Key'] = options.idempotencyKey
  }
  return new Promise((resolve, reject) => {
    uni.request({
      url,
      method: options.method,
      data: options.data,
      header: headers,
      success: (res) => {
        if (res.statusCode < 200 || res.statusCode >= 300) {
          reject(new MobileApiError(parseApiError(res.data, res.statusCode)))
          return
        }
        try {
          resolve(options.parser(res.data))
        }
        catch (err) {
          reject(
            new MobileApiError({
              code: 'CONTRACT_MISMATCH',
              message: err instanceof Error ? err.message : '上报响应格式不符合契约',
              statusCode: res.statusCode,
            }),
          )
        }
      },
      fail: (err) => {
        reject(
          new MobileApiError({
            code: 'NETWORK_ERROR',
            message: err.errMsg || '无法连接后端服务',
          }),
        )
      },
    })
  })
}

export function uploadMobileReportAttachment(
  token: string,
  filePath: string,
): Promise<UploadedReportFile> {
  const url = buildApiUrl('/api/v1/files', getApiBaseUrl())
  return new Promise((resolve, reject) => {
    uni.uploadFile({
      url,
      filePath,
      name: 'file',
      formData: {
        purpose: 'REPORT_ATTACHMENT',
      },
      header: {
        Authorization: `Bearer ${token.trim()}`,
      },
      success: (res) => {
        let parsed: unknown = res.data
        if (typeof res.data === 'string') {
          try {
            parsed = JSON.parse(res.data)
          }
          catch {
            parsed = null
          }
        }
        if (res.statusCode < 200 || res.statusCode >= 300) {
          reject(new MobileApiError(parseApiError(parsed, res.statusCode)))
          return
        }
        try {
          resolve(parseUploadedReportFile(parsed))
        }
        catch (err) {
          reject(
            new MobileApiError({
              code: 'CONTRACT_MISMATCH',
              message: err instanceof Error ? err.message : '文件上传响应不符合契约',
              statusCode: res.statusCode,
            }),
          )
        }
      },
      fail: (err) => {
        reject(
          new MobileApiError({
            code: 'NETWORK_ERROR',
            message: err.errMsg || '上传现场照片失败',
          }),
        )
      },
    })
  })
}

export function createMobileReport(
  token: string,
  input: CreateReportFormInput,
  idempotencyKey?: string,
): Promise<ReportDetailResponse> {
  return requestReportJson({
    path: '/api/v1/reports',
    method: 'POST',
    token,
    data: buildCreateReportPayload(input),
    idempotencyKey,
    parser: parseReportDetailResponse,
  })
}

export function fetchMobileMyReports(
  token: string,
  page = 1,
  size = 20,
): Promise<ReportListResponse> {
  return requestReportJson({
    path: `/api/v1/reports?page=${page}&size=${size}`,
    method: 'GET',
    token,
    parser: parseReportListResponse,
  })
}

export function fetchMobileReportDetail(
  token: string,
  reportId: string,
): Promise<ReportDetailResponse> {
  return requestReportJson({
    path: `/api/v1/reports/${encodeURIComponent(reportId)}`,
    method: 'GET',
    token,
    parser: parseReportDetailResponse,
  })
}

export function fetchMobileReportProgress(
  token: string,
  reportId: string,
): Promise<ReportProgressResponse> {
  return requestReportJson({
    path: `/api/v1/reports/${encodeURIComponent(reportId)}/progress`,
    method: 'GET',
    token,
    parser: parseReportProgressResponse,
  })
}

export function addMobileReportSupplement(
  token: string,
  reportId: string,
  input: CreateSupplementFormInput,
  idempotencyKey?: string,
): Promise<ReportDetailResponse> {
  return requestReportJson({
    path: `/api/v1/reports/${encodeURIComponent(reportId)}/supplements`,
    method: 'POST',
    token,
    data: {
      content: input.content.trim(),
      attachmentIds: input.attachmentIds,
    },
    idempotencyKey,
    parser: parseReportDetailResponse,
  })
}
