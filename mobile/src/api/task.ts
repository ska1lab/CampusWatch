import type { UploadedReportFile } from './report-model'
import type {
  MobileTaskDetail,
  MobileTaskListResponse,
  MobileTaskStatus,
  SubmitMobileTaskFeedbackInput,
  SubmitMobileTaskFeedbackResponse,
} from './task-model'
import { MobileApiError } from './auth'
import { buildApiUrl, buildAuthHeaders, parseApiError } from './auth-model'
import { parseUploadedReportFile } from './report-model'
import {
  buildSubmitTaskFeedbackPayload,
  buildTasksQueryPath,
  parseMobileTaskDetailResponse,
  parseMobileTaskListResponse,
  parseSubmitTaskFeedbackResponse,
} from './task-model'

function getApiBaseUrl(): string | undefined {
  return import.meta.env.VITE_API_BASE_URL || import.meta.env.VITE_SERVER_BASEURL
}

export function fetchMobileMyTasks(
  token: string,
  params?: { status?: MobileTaskStatus | 'ALL', page?: number, size?: number },
): Promise<MobileTaskListResponse> {
  const url = buildApiUrl(buildTasksQueryPath(params), getApiBaseUrl())
  return new Promise((resolve, reject) => {
    uni.request({
      url,
      method: 'GET',
      header: buildAuthHeaders(token),
      success: (res) => {
        if (res.statusCode < 200 || res.statusCode >= 300) {
          reject(new MobileApiError(parseApiError(res.data, res.statusCode)))
          return
        }
        try {
          resolve(parseMobileTaskListResponse(res.data))
        }
        catch (err) {
          reject(
            new MobileApiError({
              code: 'CONTRACT_MISMATCH',
              message: err instanceof Error ? err.message : '任务列表响应不符合契约',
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

export function fetchMobileTaskDetail(token: string, taskId: string): Promise<MobileTaskDetail> {
  const url = buildApiUrl(`/api/v1/tasks/${encodeURIComponent(taskId)}`, getApiBaseUrl())
  return new Promise((resolve, reject) => {
    uni.request({
      url,
      method: 'GET',
      header: buildAuthHeaders(token),
      success: (res) => {
        if (res.statusCode < 200 || res.statusCode >= 300) {
          reject(new MobileApiError(parseApiError(res.data, res.statusCode)))
          return
        }
        try {
          resolve(parseMobileTaskDetailResponse(res.data))
        }
        catch (err) {
          reject(
            new MobileApiError({
              code: 'CONTRACT_MISMATCH',
              message: err instanceof Error ? err.message : '任务详情响应不符合契约',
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

export function uploadMobileFeedbackAttachment(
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
        purpose: 'FEEDBACK_ATTACHMENT',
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
              message: err instanceof Error ? err.message : '反馈附件上传响应不符合契约',
              statusCode: res.statusCode,
            }),
          )
        }
      },
      fail: (err) => {
        reject(
          new MobileApiError({
            code: 'NETWORK_ERROR',
            message: err.errMsg || '上传处置现场附件失败',
          }),
        )
      },
    })
  })
}

export function submitMobileTaskFeedback(
  token: string,
  taskId: string,
  input: SubmitMobileTaskFeedbackInput,
  idempotencyKey?: string,
): Promise<SubmitMobileTaskFeedbackResponse> {
  const url = buildApiUrl(`/api/v1/tasks/${encodeURIComponent(taskId)}/feedback`, getApiBaseUrl())
  const headers = buildAuthHeaders(token)
  if (idempotencyKey?.trim()) {
    headers['Idempotency-Key'] = idempotencyKey.trim()
  }
  return new Promise((resolve, reject) => {
    uni.request({
      url,
      method: 'POST',
      data: buildSubmitTaskFeedbackPayload(input),
      header: headers,
      success: (res) => {
        if (res.statusCode < 200 || res.statusCode >= 300) {
          reject(new MobileApiError(parseApiError(res.data, res.statusCode)))
          return
        }
        try {
          resolve(parseSubmitTaskFeedbackResponse(res.data))
        }
        catch (err) {
          reject(
            new MobileApiError({
              code: 'CONTRACT_MISMATCH',
              message: err instanceof Error ? err.message : '任务反馈响应不符合契约',
              statusCode: res.statusCode,
            }),
          )
        }
      },
      fail: (err) => {
        reject(
          new MobileApiError({
            code: 'NETWORK_ERROR',
            message: err.errMsg || '提交任务反馈失败',
          }),
        )
      },
    })
  })
}
