import type { CreateQaAnswerPayload, QaAnswerDetail } from './qa-model'
import { MobileApiError } from './auth'
import { buildApiUrl, buildAuthHeaders, parseApiError } from './auth-model'
import {
  buildQaRequestBody,
  createQaStreamReducer,
  findHeaderCaseInsensitive,
  parseQaAnswerResponse,
} from './qa-model'

function getApiBaseUrl(): string | undefined {
  return import.meta.env.VITE_API_BASE_URL || import.meta.env.VITE_SERVER_BASEURL
}

export function fetchMobileQaAnswer(token: string, answerId: string): Promise<QaAnswerDetail> {
  const url = buildApiUrl(`/api/v1/knowledge/answers/${encodeURIComponent(answerId)}`, getApiBaseUrl())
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
          resolve(parseQaAnswerResponse(res.data))
        }
        catch (err) {
          reject(
            new MobileApiError({
              code: 'CONTRACT_MISMATCH',
              message: err instanceof Error ? err.message : '问答详情响应不符合契约',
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

/**
 * Non-streaming JSON fallback (`Accept: application/json`) returning identical citations and final status.
 */
export function askMobileQaJson(
  token: string,
  payload: CreateQaAnswerPayload,
  idempotencyKey?: string,
): Promise<QaAnswerDetail> {
  const url = buildApiUrl('/api/v1/knowledge/answers', getApiBaseUrl())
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
      data: buildQaRequestBody(payload),
      header: headers,
      success: (res) => {
        if (res.statusCode < 200 || res.statusCode >= 300) {
          reject(new MobileApiError(parseApiError(res.data, res.statusCode)))
          return
        }
        try {
          resolve(parseQaAnswerResponse(res.data))
        }
        catch (err) {
          reject(
            new MobileApiError({
              code: 'CONTRACT_MISMATCH',
              message: err instanceof Error ? err.message : '问答 JSON 响应不符合契约',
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

export interface MobileQaStreamOptions {
  idempotencyKey?: string
  preferStreaming?: boolean
  onAnswerId?: (answerId: string) => void
  onPreviewUpdate?: (previewText: string) => void
}

export interface MobileQaStreamResult {
  answer: QaAnswerDetail
  transport: 'sse-fetch' | 'sse-chunked' | 'json-fallback'
  recoveredAfterDisconnect: boolean
}

interface ChunkedRequestTask {
  onHeadersReceived?: (cb: (res: { header?: Record<string, unknown> }) => void) => void
  onChunkReceived?: (cb: (res: { data: ArrayBuffer }) => void) => void
}

/**
 * Cross-platform grounded QA adapter:
 * - H5: uses `fetch` + `ReadableStream` + pure TS SSE reducer.
 * - WeChat Mini Program: uses `uni.request({ enableChunked: true })` + `onChunkReceived` ArrayBuffer.
 * - Automatic degradation: falls back to `askMobileQaJson` when chunked streaming is disabled or unsupported.
 * - Disconnect recovery: whenever `Location` / `answerId` was received before interruption, queries GET to recover the same answer.
 */
export async function askMobileQa(
  token: string,
  payload: CreateQaAnswerPayload,
  options: MobileQaStreamOptions = {},
): Promise<MobileQaStreamResult> {
  if (options.preferStreaming === false) {
    const answer = await askMobileQaJson(token, payload, options.idempotencyKey)
    options.onAnswerId?.(answer.answerId)
    return {
      answer,
      transport: 'json-fallback',
      recoveredAfterDisconnect: false,
    }
  }

  // #ifdef H5
  if (typeof fetch === 'function' && typeof ReadableStream !== 'undefined') {
    return askViaFetchSse(token, payload, options)
  }
  const h5Fallback = await askMobileQaJson(token, payload, options.idempotencyKey)
  options.onAnswerId?.(h5Fallback.answerId)
  return {
    answer: h5Fallback,
    transport: 'json-fallback',
    recoveredAfterDisconnect: false,
  }
  // #endif

  // #ifndef H5
  return askViaUniChunkedOrFallback(token, payload, options)
  // #endif
}

async function askViaFetchSse(
  token: string,
  payload: CreateQaAnswerPayload,
  options: MobileQaStreamOptions,
): Promise<MobileQaStreamResult> {
  const url = buildApiUrl('/api/v1/knowledge/answers', getApiBaseUrl())
  const headers: Record<string, string> = {
    ...buildAuthHeaders(token),
    Accept: 'text/event-stream',
    'Content-Type': 'application/json',
  }
  if (options.idempotencyKey?.trim()) {
    headers['Idempotency-Key'] = options.idempotencyKey.trim()
  }

  const reducer = createQaStreamReducer()
  let notifiedId: string | null = null
  const notifyIdIfReady = () => {
    const id = reducer.getSnapshot().answerId
    if (id && id !== notifiedId) {
      notifiedId = id
      options.onAnswerId?.(id)
    }
  }

  const response = await fetch(url, {
    method: 'POST',
    headers,
    body: JSON.stringify(buildQaRequestBody(payload)),
  })

  if (!response.ok) {
    let rawError: unknown = null
    try {
      rawError = await response.json()
    }
    catch {
      // Non-JSON error body
    }
    throw new MobileApiError(parseApiError(rawError, response.status))
  }

  reducer.applyLocationHeader(response.headers.get('Location'))
  notifyIdIfReady()

  if (!response.body) {
    const id = reducer.getSnapshot().answerId
    if (id) {
      const recovered = await fetchMobileQaAnswer(token, id)
      return { answer: recovered, transport: 'sse-fetch', recoveredAfterDisconnect: true }
    }
    const fallback = await askMobileQaJson(token, payload, options.idempotencyKey)
    return { answer: fallback, transport: 'json-fallback', recoveredAfterDisconnect: false }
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
        notifyIdIfReady()
        options.onPreviewUpdate?.(reducer.getSnapshot().previewText)
      }
    }
    reducer.flush()
    notifyIdIfReady()
    options.onPreviewUpdate?.(reducer.getSnapshot().previewText)
  }
  catch (err) {
    const id = reducer.getSnapshot().answerId
    if (id) {
      disconnected = true
    }
    else {
      throw err
    }
  }
  finally {
    reader.releaseLock()
  }

  const answerId = reducer.getSnapshot().answerId
  if (!answerId) {
    throw new MobileApiError({
      code: 'CONTRACT_MISMATCH',
      message: '流式响应缺少可恢复的回答标识（Location / answerId）',
    })
  }

  const answer = await fetchMobileQaAnswer(token, answerId)
  return {
    answer,
    transport: 'sse-fetch',
    recoveredAfterDisconnect: disconnected,
  }
}

async function askViaUniChunkedOrFallback(
  token: string,
  payload: CreateQaAnswerPayload,
  options: MobileQaStreamOptions,
): Promise<MobileQaStreamResult> {
  const url = buildApiUrl('/api/v1/knowledge/answers', getApiBaseUrl())
  const headers: Record<string, string> = {
    ...buildAuthHeaders(token),
    Accept: 'text/event-stream',
    'Content-Type': 'application/json',
  }
  if (options.idempotencyKey?.trim()) {
    headers['Idempotency-Key'] = options.idempotencyKey.trim()
  }

  const reducer = createQaStreamReducer()
  let notifiedId: string | null = null
  const notifyIdIfReady = () => {
    const id = reducer.getSnapshot().answerId
    if (id && id !== notifiedId) {
      notifiedId = id
      options.onAnswerId?.(id)
    }
  }

  try {
    const streamOutcome = await new Promise<{ unsupported?: boolean, disconnected?: boolean }>(
      (resolve, reject) => {
        let settled = false
        let receivedAnyChunk = false

        const task = uni.request({
          url,
          method: 'POST',
          data: buildQaRequestBody(payload),
          header: headers,
          enableChunked: true,
          responseType: 'arraybuffer',
          success: (res) => {
            if (settled) {
              return
            }
            settled = true
            const loc = findHeaderCaseInsensitive(
              res.header as Record<string, unknown> | undefined,
              'Location',
            )
            reducer.applyLocationHeader(loc)
            notifyIdIfReady()

            if (res.statusCode < 200 || res.statusCode >= 300) {
              reject(new MobileApiError(parseApiError(res.data, res.statusCode)))
              return
            }
            if (!receivedAnyChunk && res.data instanceof ArrayBuffer && res.data.byteLength > 0) {
              reducer.pushChunk(res.data)
              notifyIdIfReady()
              options.onPreviewUpdate?.(reducer.getSnapshot().previewText)
            }
            reducer.flush()
            notifyIdIfReady()
            resolve({})
          },
          fail: (err) => {
            if (settled) {
              return
            }
            settled = true
            if (reducer.getSnapshot().answerId) {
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
        }) as unknown as ChunkedRequestTask | undefined

        if (!task || typeof task.onChunkReceived !== 'function') {
          settled = true
          resolve({ unsupported: true })
          return
        }

        task.onHeadersReceived?.((headerEvent) => {
          const loc = findHeaderCaseInsensitive(headerEvent.header, 'Location')
          reducer.applyLocationHeader(loc)
          notifyIdIfReady()
        })

        task.onChunkReceived((chunkEvent) => {
          if (chunkEvent?.data) {
            receivedAnyChunk = true
            reducer.pushChunk(chunkEvent.data)
            notifyIdIfReady()
            options.onPreviewUpdate?.(reducer.getSnapshot().previewText)
          }
        })
      },
    )

    if (streamOutcome.unsupported) {
      const fallback = await askMobileQaJson(token, payload, options.idempotencyKey)
      options.onAnswerId?.(fallback.answerId)
      return {
        answer: fallback,
        transport: 'json-fallback',
        recoveredAfterDisconnect: false,
      }
    }

    const answerId = reducer.getSnapshot().answerId
    if (!answerId) {
      const fallback = await askMobileQaJson(token, payload, options.idempotencyKey)
      options.onAnswerId?.(fallback.answerId)
      return {
        answer: fallback,
        transport: 'json-fallback',
        recoveredAfterDisconnect: false,
      }
    }

    const answer = await fetchMobileQaAnswer(token, answerId)
    return {
      answer,
      transport: 'sse-chunked',
      recoveredAfterDisconnect: Boolean(streamOutcome.disconnected),
    }
  }
  catch (err) {
    const answerId = reducer.getSnapshot().answerId
    if (answerId) {
      const recovered = await fetchMobileQaAnswer(token, answerId)
      return {
        answer: recovered,
        transport: 'sse-chunked',
        recoveredAfterDisconnect: true,
      }
    }
    throw err
  }
}
