import axios, { AxiosError, AxiosHeaders, type AxiosInstance } from 'axios'

const DEFAULT_API_BASE_URL = 'http://localhost:8080'
const DEFAULT_TIMEOUT_MS = 10000

export interface ApiErrorPayload {
  code?: string
  message?: string
  traceId?: string
}

export class ApiError extends Error {
  readonly status?: number
  readonly code?: string
  readonly traceId?: string
  readonly cause?: unknown

  constructor(
    message: string,
    options?: {
      status?: number
      code?: string
      traceId?: string
      cause?: unknown
    },
  ) {
    super(message)
    this.name = 'ApiError'
    this.status = options?.status
    this.code = options?.code
    this.traceId = options?.traceId
    this.cause = options?.cause
  }
}

export interface HttpAuthHooks {
  getAccessToken?: () => string | null | undefined
  onUnauthorized?: (error: ApiError) => void
}

let authHooks: HttpAuthHooks = {}

/**
 * Register authentication token provider and 401 unauthorized callback
 * for the shared Axios HTTP client.
 */
export function configureHttpAuth(hooks: HttpAuthHooks): void {
  authHooks = hooks
}

export function resetHttpAuth(): void {
  authHooks = {}
}

export function getApiBaseUrl(): string {
  const configured = import.meta.env.VITE_API_BASE_URL
  return (configured?.trim() || DEFAULT_API_BASE_URL).replace(/\/+$/, '')
}

function parseErrorPayload(data: unknown): ApiErrorPayload {
  if (!data || typeof data !== 'object') {
    return {}
  }
  const record = data as Record<string, unknown>
  return {
    code: typeof record.code === 'string' ? record.code : undefined,
    message: typeof record.message === 'string' ? record.message : undefined,
    traceId: typeof record.traceId === 'string' ? record.traceId : undefined,
  }
}

export function normalizeHttpError(error: unknown): ApiError {
  if (error instanceof ApiError) {
    return error
  }
  if (axios.isAxiosError(error)) {
    const axiosError = error as AxiosError<unknown>
    const status = axiosError.response?.status
    const payload = parseErrorPayload(axiosError.response?.data)
    const message =
      payload.message ||
      (status !== undefined
        ? `Request failed with HTTP ${status}`
        : axiosError.message || 'Unable to reach backend')
    return new ApiError(message, {
      status,
      code: payload.code,
      traceId: payload.traceId,
      cause: error,
    })
  }
  if (error instanceof Error) {
    return new ApiError(error.message, { cause: error })
  }
  return new ApiError('Unexpected network error', { cause: error })
}

export function createHttpClient(baseURL = getApiBaseUrl()): AxiosInstance {
  const instance = axios.create({
    baseURL,
    timeout: DEFAULT_TIMEOUT_MS,
    headers: {
      Accept: 'application/json',
    },
  })

  instance.interceptors.request.use((config) => {
    const token = authHooks.getAccessToken?.()?.trim()
    if (token) {
      const headers = AxiosHeaders.from(config.headers)
      if (!headers.has('Authorization')) {
        headers.set('Authorization', `Bearer ${token}`)
      }
      config.headers = headers
    }
    return config
  })

  instance.interceptors.response.use(
    (response) => response,
    (error: unknown) => {
      const apiError = normalizeHttpError(error)
      if (apiError.status === 401) {
        authHooks.onUnauthorized?.(apiError)
      }
      return Promise.reject(apiError)
    },
  )

  return instance
}

export const http = createHttpClient()
