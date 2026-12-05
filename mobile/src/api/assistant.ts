import type { CreateReportFollowUpPayload, MobileAssistantRunDetail } from './assistant-model'
import { MobileApiError } from './auth'
import { buildApiUrl, buildAuthHeaders, parseApiError } from './auth-model'
import {
  buildReportFollowUpRequestBody,
  createAssistantStreamReducer,
  parseAssistantRunResponse,
} from './assistant-model'
import { findHeaderCaseInsensitive } from './qa-model'

function getApiBaseUrl(): string | undefined {
  return import.meta.env.VITE_API_BASE_URL || import.meta.env.VITE_SERVER_BASEURL
}

export function fetchMobileAssistantRun(
  token: string,
  runId: string,
): Promise<MobileAssistantRunDetail> {
  const url = buildApiUrl(`/api/v1/assistant/runs/${encodeURIComponent(runId)}`, getApiBaseUrl())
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
          resolve(parseAssistantRunResponse(res.data))
        }
        catch (err) {
          reject(
            new MobileApiError({
              code: 'CONTRACT_MISMATCH',
              message: err instanceof Error ? err.message : '智能体运行详情响应不符合契约',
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

export function runMobileReportFollowUpJson(
  token: string,
  payload: CreateReportFollowUpPayload,
  idempotencyKey?: string,
): Promise<MobileAssistantRunDetail> {
  const url = buildApiUrl('/api/v1/assistant/runs', getApiBaseUrl())
  const headers: Record<string, string> = {
    ...buildAuthHeaders(token),
    Accept: 'application/json',
    'Content-Type': 'application/json',
  }
  if (idempotencyKey?.trim()) {
    headers['Idempotency-Key'] = idempotencyKey.trim()
  }
  return new Promise((resolve, reject) => {
    uni.request({
      url,
      method: 'POST',
      data: buildReportFollowUpRequestBody(payload),
      header: headers,
      success: (res) => {
        if (res.statusCode < 200 || res.statusCode >= 300) {
          reject(new MobileApiError(parseApiError(res.data, res.statusCode)))
          return
        }
        try {
          resolve(parseAssistantRunResponse(res.data))
        }
        catch (err) {
          reject(
            new MobileApiError({
              code: 'CONTRACT_MISMATCH',
              message: err instanceof Error ? err.message : '智能体追问响应不符合契约',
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

export interface MobileFollowUpOptions {
  idempotencyKey?: string
  preferStreaming?: boolean
  onPreviewUpdate?: (previewText: string) => void
}

export interface MobileFollowUpResult {
  run: MobileAssistantRunDetail
  transport: 'sse-fetch' | 'sse-chunked' | 'json-fallback'
  recoveredAfterDisconnect: boolean
}

interface ChunkedTask {
  onHeadersReceived?: (cb: (res: { header?: Record<string, unknown> }) => void) => void
  onChunkReceived?: (cb: (res: { data: ArrayBuffer }) => void) => void
}

export async function runMobileReportFollowUp(
  token: string,
  payload: CreateReportFollowUpPayload,
  options: MobileFollowUpOptions = {},
): Promise<MobileFollowUpResult> {
  if (options.preferStreaming === false) {
    const run = await runMobileReportFollowUpJson(token, payload, options.idempotencyKey)
    return { run, transport: 'json-fallback', recoveredAfterDisconnect: false }
  }

  // #ifdef H5
  if (typeof fetch === 'function' && typeof ReadableStream !== 'undefined') {
    return runViaFetchSse(token, payload, options)
  }
  const h5Fallback = await runMobileReportFollowUpJson(token, payload, options.idempotencyKey)
  return { run: h5Fallback, transport: 'json-fallback', recoveredAfterDisconnect: false }
  // #endif

  // #ifndef H5
  return runViaUniChunkedOrFallback(token, payload, options)
  // #endif
}

async function runViaFetchSse(
  token: string,
  payload: CreateReportFollowUpPayload,
  options: MobileFollowUpOptions,
): Promise<MobileFollowUpResult> {
  const url = buildApiUrl('/api/v1/assistant/runs', getApiBaseUrl())
  const headers: Record<string, string> = {
    ...buildAuthHeaders(token),
    Accept: 'text/event-stream',
    'Content-Type': 'application/json',
  }
  if (options.idempotencyKey?.trim()) {
    headers['Idempotency-Key'] = options.idempotencyKey.trim()
  }

  const reducer = createAssistantStreamReducer()
  const response = await fetch(url, {
    method: 'POST',
    headers,
    body: JSON.stringify(buildReportFollowUpRequestBody(payload)),
  })

  if (!response.ok) {
    let rawError: unknown = null
    try {
      rawError = await response.json()
    }
    catch {
      // ignore non-JSON body
    }
    throw new MobileApiError(parseApiError(rawError, response.status))
  }

  reducer.applyLocationHeader(response.headers.get('Location'))

  if (!response.body) {
    const id = reducer.getSnapshot().runId
    if (id) {
      const recovered = await fetchMobileAssistantRun(token, id)
      return { run: recovered, transport: 'sse-fetch', recoveredAfterDisconnect: true }
    }
    const fallback = await runMobileReportFollowUpJson(token, payload, options.idempotencyKey)
    return { run: fallback, transport: 'json-fallback', recoveredAfterDisconnect: false }
  }

  const reader = response.body.getReader()
  let disconnected = false
  try {
    while (true) {
      const { done, value } = await reader.read()
      if (done) {
        break
      }
      if (value && value.byteLength > 0) {
        reducer.pushChunk(value)
        options.onPreviewUpdate?.(reducer.getSnapshot().previewText)
      }
    }
    reducer.flush()
    options.onPreviewUpdate?.(reducer.getSnapshot().previewText)
  }
  catch (err) {
    if (reducer.getSnapshot().runId) {
      disconnected = true
    }
    else {
      throw err
    }
  }
  finally {
    reader.releaseLock()
  }

  const runId = reducer.getSnapshot().runId
  if (!runId) {
    throw new MobileApiError({
      code: 'CONTRACT_MISMATCH',
      message: '流式响应缺少可恢复的智能体运行标识（Location / runId）',
    })
  }

  const run = await fetchMobileAssistantRun(token, runId)
  return { run, transport: 'sse-fetch', recoveredAfterDisconnect: disconnected }
}

async function runViaUniChunkedOrFallback(
  token: string,
  payload: CreateReportFollowUpPayload,
  options: MobileFollowUpOptions,
): Promise<MobileFollowUpResult> {
  const url = buildApiUrl('/api/v1/assistant/runs', getApiBaseUrl())
  const headers: Record<string, string> = {
    ...buildAuthHeaders(token),
    Accept: 'text/event-stream',
    'Content-Type': 'application/json',
  }
  if (options.idempotencyKey?.trim()) {
    headers['Idempotency-Key'] = options.idempotencyKey.trim()
  }

  const reducer = createAssistantStreamReducer()
  try {
    const outcome = await new Promise<{ unsupported?: boolean, disconnected?: boolean }>(
      (resolve, reject) => {
        let settled = false
        let receivedAnyChunk = false

        const task = uni.request({
          url,
          method: 'POST',
          data: buildReportFollowUpRequestBody(payload),
          header: headers,
          enableChunked: true,
          responseType: 'arraybuffer',
          success: (res) => {
            if (settled) {
              return
            }
            settled = true
            reducer.applyLocationHeader(
              findHeaderCaseInsensitive(res.header as Record<string, unknown> | undefined, 'Location'),
            )
            if (res.statusCode < 200 || res.statusCode >= 300) {
              reject(new MobileApiError(parseApiError(res.data, res.statusCode)))
              return
            }
            if (!receivedAnyChunk && res.data instanceof ArrayBuffer && res.data.byteLength > 0) {
              reducer.pushChunk(res.data)
              options.onPreviewUpdate?.(reducer.getSnapshot().previewText)
            }
            reducer.flush()
            resolve({})
          },
          fail: (err) => {
            if (settled) {
              return
            }
            settled = true
            if (reducer.getSnapshot().runId) {
              resolve({ disconnected: true })
              return
            }
            reject(
              new MobileApiError({
                code: 'NETWORK_ERROR',
                message: err.errMsg || '分块流式连接失败',
              }),
            )
          },
        }) as unknown as ChunkedTask | undefined

        if (!task || typeof task.onChunkReceived !== 'function') {
          settled = true
          resolve({ unsupported: true })
          return
        }

        task.onHeadersReceived?.((headerEvent) => {
          reducer.applyLocationHeader(findHeaderCaseInsensitive(headerEvent.header, 'Location'))
        })

        task.onChunkReceived((chunkEvent) => {
          if (chunkEvent?.data) {
            receivedAnyChunk = true
            reducer.pushChunk(chunkEvent.data)
            options.onPreviewUpdate?.(reducer.getSnapshot().previewText)
          }
        })
      },
    )

    if (outcome.unsupported) {
      const fallback = await runMobileReportFollowUpJson(token, payload, options.idempotencyKey)
      return { run: fallback, transport: 'json-fallback', recoveredAfterDisconnect: false }
    }

    const runId = reducer.getSnapshot().runId
    if (!runId) {
      const fallback = await runMobileReportFollowUpJson(token, payload, options.idempotencyKey)
      return { run: fallback, transport: 'json-fallback', recoveredAfterDisconnect: false }
    }

    const run = await fetchMobileAssistantRun(token, runId)
    return {
      run,
      transport: 'sse-chunked',
      recoveredAfterDisconnect: Boolean(outcome.disconnected),
    }
  }
  catch (err) {
    const runId = reducer.getSnapshot().runId
    if (runId) {
      const recovered = await fetchMobileAssistantRun(token, runId)
      return { run: recovered, transport: 'sse-chunked', recoveredAfterDisconnect: true }
    }
    throw err
  }
}
