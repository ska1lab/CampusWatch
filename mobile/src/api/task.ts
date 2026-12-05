import type {
  MobileTaskDetail,
  MobileTaskListResponse,
  MobileTaskStatus,
} from './task-model'
import { MobileApiError } from './auth'
import { buildApiUrl, buildAuthHeaders, parseApiError } from './auth-model'
import {
  buildTasksQueryPath,
  parseMobileTaskDetailResponse,
  parseMobileTaskListResponse,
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
