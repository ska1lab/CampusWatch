import { AxiosError, AxiosHeaders, type InternalAxiosRequestConfig } from 'axios'
import { afterEach, describe, expect, it, vi } from 'vitest'
import {
  ApiError,
  configureHttpAuth,
  createHttpClient,
  http,
  normalizeHttpError,
  resetHttpAuth,
} from '@/api/http'
import { fetchHealth, parseHealthResponse } from '@/api/health'

describe('http client & health api', () => {
  afterEach(() => {
    resetHttpAuth()
    vi.restoreAllMocks()
  })

  it('attaches Bearer token from auth hook on outgoing requests', async () => {
    configureHttpAuth({
      getAccessToken: () => 'test-jwt-token',
    })

    let capturedAuthHeader: unknown
    const client = createHttpClient('http://localhost:8080')
    client.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
      capturedAuthHeader = AxiosHeaders.from(config.headers).get('Authorization')
      return {
        data: { ok: true },
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      }
    }

    const res = await client.get('/api/v1/health')
    expect(res.data).toEqual({ ok: true })
    expect(capturedAuthHeader).toBe('Bearer test-jwt-token')
  })

  it('triggers onUnauthorized and normalizes 401 backend error payloads', async () => {
    const onUnauthorized = vi.fn<(error: ApiError) => void>()
    configureHttpAuth({ onUnauthorized })

    const client = createHttpClient('http://localhost:8080')
    client.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
      throw new AxiosError(
        'Unauthorized',
        'ERR_BAD_REQUEST',
        config,
        undefined,
        {
          data: {
            code: 'UNAUTHORIZED',
            message: 'Token expired',
            traceId: 'trace-123',
          },
          status: 401,
          statusText: 'Unauthorized',
          headers: {},
          config,
        },
      )
    }

    await expect(client.get('/api/v1/protected')).rejects.toMatchObject({
      name: 'ApiError',
      status: 401,
      code: 'UNAUTHORIZED',
      message: 'Token expired',
      traceId: 'trace-123',
    })
    expect(onUnauthorized).toHaveBeenCalledTimes(1)
    expect(onUnauthorized.mock.calls[0]?.[0]).toBeInstanceOf(ApiError)
  })

  it('normalizes unknown error instances into ApiError', () => {
    const normalized = normalizeHttpError(new Error('Connection refused'))
    expect(normalized).toBeInstanceOf(ApiError)
    expect(normalized.message).toBe('Connection refused')
  })

  it('validates health payload against /api/v1/health contract', async () => {
    vi.spyOn(http, 'get').mockResolvedValue({
      data: {
        status: 'DEGRADED',
        service: 'campuswatch-backend',
        timestamp: '2026-12-03T12:00:00Z',
        database: 'DOWN',
      },
    })

    const result = await fetchHealth('http://localhost:9000/')
    expect(result).toEqual({
      status: 'DEGRADED',
      service: 'campuswatch-backend',
      timestamp: '2026-12-03T12:00:00Z',
      database: 'DOWN',
    })
    expect(http.get).toHaveBeenCalledWith('/api/v1/health', {
      baseURL: 'http://localhost:9000',
    })

    expect(() => parseHealthResponse({ status: 'UNKNOWN' })).toThrow(
      'Health response does not match /api/v1/health contract',
    )
  })
})
