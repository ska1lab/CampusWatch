import type {
  InboxDetailResponse,
  InboxListResponse,
  InboxReceiptResponse,
  InboxStatusFilter,
} from './inbox-model'
import { MobileApiError } from './auth'
import { buildApiUrl, buildAuthHeaders, parseApiError } from './auth-model'
import {
  parseInboxDetailResponse,
  parseInboxListResponse,
  parseInboxReceiptResponse,
} from './inbox-model'

function getApiBaseUrl(): string | undefined {
  return import.meta.env.VITE_API_BASE_URL || import.meta.env.VITE_SERVER_BASEURL
}

function requestInboxJson<T>(options: {
  path: string
  method: 'GET' | 'PUT'
  token: string
  parser: (raw: unknown) => T
}): Promise<T> {
  const url = buildApiUrl(options.path, getApiBaseUrl())
  return new Promise((resolve, reject) => {
    uni.request({
      url,
      method: options.method,
      header: buildAuthHeaders(options.token),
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
              message: err instanceof Error ? err.message : '消息中心响应格式不符合契约',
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

export function fetchMobileInbox(
  token: string,
  status: InboxStatusFilter = 'ALL',
  page = 1,
  size = 20,
): Promise<InboxListResponse> {
  const query = `status=${encodeURIComponent(status)}&page=${page}&size=${size}`
  return requestInboxJson({
    path: `/api/v1/inbox?${query}`,
    method: 'GET',
    token,
    parser: parseInboxListResponse,
  })
}

export function fetchMobileInboxDetail(
  token: string,
  deliveryId: string,
): Promise<InboxDetailResponse> {
  return requestInboxJson({
    path: `/api/v1/inbox/${encodeURIComponent(deliveryId)}`,
    method: 'GET',
    token,
    parser: parseInboxDetailResponse,
  })
}

export function markMobileInboxRead(
  token: string,
  deliveryId: string,
): Promise<InboxReceiptResponse> {
  return requestInboxJson({
    path: `/api/v1/inbox/${encodeURIComponent(deliveryId)}/read`,
    method: 'PUT',
    token,
    parser: parseInboxReceiptResponse,
  })
}

export function acknowledgeMobileInboxDelivery(
  token: string,
  deliveryId: string,
): Promise<InboxReceiptResponse> {
  return requestInboxJson({
    path: `/api/v1/inbox/${encodeURIComponent(deliveryId)}/acknowledgement`,
    method: 'PUT',
    token,
    parser: parseInboxReceiptResponse,
  })
}
