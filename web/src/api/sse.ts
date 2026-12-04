import { ApiError, getApiBaseUrl } from './http'
import { createSseFrameParser, type SseEvent } from './sse-parser'

export interface StreamSseRequestOptions {
  path: string
  body: unknown
  baseUrl?: string
  token?: string | null
  headers?: Record<string, string>
  signal?: AbortSignal
  fetchImpl?: typeof fetch
  onResponseHeaders?: (headers: Headers) => void
  onEvent: (event: SseEvent) => void
}

function buildTargetUrl(path: string, baseUrl?: string): string {
  const root = (baseUrl?.trim() || getApiBaseUrl()).replace(/\/+$/, '')
  const normalizedPath = path.startsWith('/') ? path : `/${path}`
  return `${root}${normalizedPath}`
}

/**
 * Browser fetch + ReadableStream SSE POST client adhering to docs/contracts/README.md.
 * Uses Authorization: Bearer <token> instead of EventSource.
 */
export async function streamSsePost(options: StreamSseRequestOptions): Promise<SseEvent[]> {
  const fetchFn = options.fetchImpl ?? fetch
  const headers: Record<string, string> = {
    Accept: 'text/event-stream',
    'Content-Type': 'application/json',
    ...options.headers,
  }
  const trimmedToken = options.token?.trim()
  if (trimmedToken && !headers.Authorization) {
    headers.Authorization = `Bearer ${trimmedToken}`
  }

  const response = await fetchFn(buildTargetUrl(options.path, options.baseUrl), {
    method: 'POST',
    headers,
    body: JSON.stringify(options.body),
    signal: options.signal,
  })

  if (!response.ok) {
    let errorCode: string | undefined
    let errorMessage = `SSE request failed with HTTP ${response.status}`
    let traceId: string | undefined
    try {
      const payload = (await response.json()) as Record<string, unknown>
      if (typeof payload.code === 'string') errorCode = payload.code
      if (typeof payload.message === 'string') errorMessage = payload.message
      if (typeof payload.traceId === 'string') traceId = payload.traceId
    } catch {
      // Non-JSON error body
    }
    throw new ApiError(errorMessage, {
      status: response.status,
      code: errorCode,
      traceId,
    })
  }

  options.onResponseHeaders?.(response.headers)

  if (!response.body) {
    throw new ApiError('Response body stream is unavailable')
  }

  const parser = createSseFrameParser()
  const reader = response.body.getReader()
  const collected: SseEvent[] = []

  try {
    while (true) {
      const { done, value } = await reader.read()
      if (done) {
        break
      }
      if (value && value.byteLength > 0) {
        const events = parser.pushBytes(value)
        for (const event of events) {
          collected.push(event)
          options.onEvent(event)
        }
      }
    }
    const trailing = parser.flush()
    for (const event of trailing) {
      collected.push(event)
      options.onEvent(event)
    }
  } finally {
    reader.releaseLock()
  }

  return collected
}
