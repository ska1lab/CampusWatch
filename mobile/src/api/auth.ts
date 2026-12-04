import type {
  ActorProfile,
  CampusListResponse,
  ParsedApiError,
  SignInRequest,
  SignInResponse,
} from './auth-model'
import {
  buildApiUrl,
  buildAuthHeaders,
  parseActorProfile,
  parseApiError,
  parseCampusListResponse,
  parseSignInResponse,
} from './auth-model'

export class MobileApiError extends Error {
  readonly code: string
  readonly statusCode?: number
  readonly traceId?: string

  constructor(parsed: ParsedApiError) {
    super(parsed.message)
    this.name = 'MobileApiError'
    this.code = parsed.code
    this.statusCode = parsed.statusCode
    this.traceId = parsed.traceId
  }
}

function getApiBaseUrl(): string | undefined {
  return import.meta.env.VITE_API_BASE_URL || import.meta.env.VITE_SERVER_BASEURL
}

function requestJson<T>(options: {
  path: string
  method: 'GET' | 'POST' | 'DELETE'
  token?: string | null
  data?: Record<string, unknown>
  parser?: (raw: unknown) => T
}): Promise<T> {
  const url = buildApiUrl(options.path, getApiBaseUrl())
  return new Promise((resolve, reject) => {
    uni.request({
      url,
      method: options.method,
      data: options.data,
      header: buildAuthHeaders(options.token),
      success: (res) => {
        if (res.statusCode < 200 || res.statusCode >= 300) {
          reject(new MobileApiError(parseApiError(res.data, res.statusCode)))
          return
        }
        if (!options.parser) {
          resolve(undefined as T)
          return
        }
        try {
          resolve(options.parser(res.data))
        }
        catch (err) {
          reject(
            new MobileApiError({
              code: 'CONTRACT_MISMATCH',
              message: err instanceof Error ? err.message : '响应格式不符合契约',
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

export function signInWithMockAccount(payload: SignInRequest): Promise<SignInResponse> {
  return requestJson({
    path: '/api/v1/auth/sessions',
    method: 'POST',
    data: {
      login: payload.login,
      password: payload.password,
    },
    parser: parseSignInResponse,
  })
}

export function revokeCurrentMobileSession(token: string): Promise<void> {
  return requestJson<void>({
    path: '/api/v1/auth/sessions/current',
    method: 'DELETE',
    token,
  })
}

export function fetchCurrentActorProfile(token: string): Promise<ActorProfile> {
  return requestJson({
    path: '/api/v1/auth/me',
    method: 'GET',
    token,
    parser: parseActorProfile,
  })
}

export function fetchMobileCampuses(
  token: string,
  scope?: 'MANAGED' | 'REPORTING',
): Promise<CampusListResponse> {
  const path = scope ? `/api/v1/campuses?scope=${encodeURIComponent(scope)}` : '/api/v1/campuses'
  return requestJson({
    path,
    method: 'GET',
    token,
    parser: parseCampusListResponse,
  })
}
