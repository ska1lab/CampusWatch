import { http } from '@/api/http'
import { streamSsePost } from '@/api/sse'
import type { SseEvent } from '@/api/sse-parser'

export type QaContextType = 'GENERAL' | 'INCIDENT' | 'REPORT'
export type QaAnswerStatus =
  | 'ANSWERED'
  | 'NEEDS_CLARIFICATION'
  | 'INSUFFICIENT_EVIDENCE'
  | 'CONFLICT'
  | 'FAILED'
export type QaClaimEvidenceStatus = 'SUPPORTED' | 'UNSUPPORTED' | 'CONFLICTING'

export interface CreateQaAnswerRequest {
  question: string
  campusId?: string | null
  contextType?: QaContextType
  contextId?: string | null
  parentAnswerId?: string | null
  supplementFacts?: Record<string, string>
  topK?: number
  asOf?: string | null
}

export interface QaClaim {
  claimNo: number
  statement: string
  supported: boolean
  evidenceStatus: QaClaimEvidenceStatus
  citationIds: string[]
}

export interface QaCitation {
  citationId: string
  claimNo: number
  chunkId: string
  clauseVersionId: string
  clauseId: string
  clauseKey: string
  versionId: string
  edition: string
  sourceId: string
  sourceCode: string
  sourceTitle: string
  publisher: string
  locator: string
  clauseTitle: string
  quotedRange: string
  startOffset: number
  endOffset: number
  quotedText: string
  score: number
  conflictSide: string | null
}

export interface QaMissingFact {
  field: string
  label: string
  prompt: string
  required: boolean
}

export interface QaConflictGroup {
  topic: string
  sideALabel: string
  sideBLabel: string
  clauseVersionIds: string[]
}

export interface QaResolution {
  resolutionId: string
  answerId: string
  adminId: string
  adminDisplayName: string
  adoptedClauseVersionIds: string[]
  reason: string
  decidedAt: string
}

export interface QaUsage {
  promptTokens: number
  completionTokens: number
}

export interface QaAnswerResponse {
  answerId: string
  askerId: string
  parentAnswerId: string | null
  contextType: QaContextType
  contextId: string | null
  campusId: string | null
  effectiveCampusIds: string[]
  question: string
  supplementFacts: Record<string, string>
  retrievedAt: string
  status: QaAnswerStatus
  answerText: string
  claims: QaClaim[]
  citations: QaCitation[]
  missingFacts: QaMissingFact[]
  conflictSummary: string | null
  conflictGroups: QaConflictGroup[]
  resolutions: QaResolution[]
  modelName: string
  promptVersion: string
  usage: QaUsage
  errorCode: string | null
  errorMessage: string | null
  createdAt: string
}

export interface CreateQaResolutionRequest {
  adoptedClauseVersionIds: string[]
  reason: string
}

export interface QaBenchmarkPreset {
  key: string
  label: string
  description: string
  question: string
  omitCampus: boolean
}

export const QA_BENCHMARK_PRESETS: QaBenchmarkPreset[] = [
  {
    key: 'R_RAIN',
    label: 'R雨 · 暴雨积水与定级口径',
    description: '核对有效防汛条款、过滤历史旧版、不把预警颜色直接当事件定级',
    question: '东门地下通道暴雨积水该如何处置？暴雨预警颜色能直接替代事件风险等级吗？',
    omitCampus: false,
  },
  {
    key: 'R_FIRE_MISSING',
    label: 'R火 · 缺校区/地点不明追问',
    description: '不指定校区提问，验证系统只追问必要事实而不编造结论',
    question: '教学楼闻到焦糊烟味但地点不明，不知道哪栋楼，现在该怎么处置？',
    omitCampus: true,
  },
  {
    key: 'R_FIRE_GAP',
    label: 'R火 · 无适用条款（证据缺口）',
    description: '询问预案未覆盖事项，验证系统明确提示证据不足',
    question: '校园无人机航拍申请需要提前几天报备审批？',
    omitCampus: false,
  },
  {
    key: 'R_FIRE_CONFLICT',
    label: 'R火 · 有效条款冲突并列展示',
    description: '存在两份冲突有效断电规定时并列双方来源，由管理员登记采信理由',
    question: '东校区教学实验楼闻到焦糊味但尚未确认明火，是否应立即切断楼宇总电源？',
    omitCampus: false,
  },
]

export function generateQaIdempotencyKey(prefix = 'qa'): string {
  const randomPart =
    typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
      ? crypto.randomUUID()
      : `${Date.now()}-${Math.random().toString(16).slice(2, 10)}`
  return `${prefix}-${randomPart}`.slice(0, 128)
}

export function extractAnswerIdFromLocation(location: string | null | undefined): string | null {
  if (!location) {
    return null
  }
  const match = location.match(/\/api\/v1\/knowledge\/answers\/([0-9a-fA-F-]{36})/)
  return match?.[1] ?? null
}

export async function askKnowledgeQaJson(
  payload: CreateQaAnswerRequest,
  idempotencyKey?: string,
): Promise<QaAnswerResponse> {
  const headers: Record<string, string> = {
    Accept: 'application/json',
  }
  if (idempotencyKey?.trim()) {
    headers['Idempotency-Key'] = idempotencyKey.trim()
  }
  const { data } = await http.post<QaAnswerResponse>('/api/v1/knowledge/answers', payload, {
    headers,
  })
  return data
}

export async function fetchKnowledgeQaAnswer(answerId: string): Promise<QaAnswerResponse> {
  const { data } = await http.get<QaAnswerResponse>(
    `/api/v1/knowledge/answers/${encodeURIComponent(answerId)}`,
  )
  return data
}

export async function createQaConflictResolution(
  answerId: string,
  payload: CreateQaResolutionRequest,
  idempotencyKey?: string,
): Promise<QaResolution> {
  const headers: Record<string, string> = {}
  if (idempotencyKey?.trim()) {
    headers['Idempotency-Key'] = idempotencyKey.trim()
  }
  const { data } = await http.post<QaResolution>(
    `/api/v1/knowledge/answers/${encodeURIComponent(answerId)}/resolutions`,
    payload,
    { headers },
  )
  return data
}

export interface StreamQaAnswerOptions {
  token: string | null
  idempotencyKey?: string
  signal?: AbortSignal
  fetchImpl?: typeof fetch
  fetchAnswerImpl?: (answerId: string) => Promise<QaAnswerResponse>
  onAnswerId?: (answerId: string) => void
  onDelta?: (chunk: string, accumulated: string) => void
  onTerminalEvent?: (event: SseEvent) => void
}

export interface StreamQaAnswerResult {
  answer: QaAnswerResponse
  answerId: string
  streamedText: string
  recoveredAfterDisconnect: boolean
  terminalEvent: 'done' | 'error' | null
}

/**
 * Streams a grounded QA answer over POST SSE (`Accept: text/event-stream`), captures `Location`
 * immediately for disconnect recovery, and resolves the authoritative persisted answer via GET.
 */
export async function askKnowledgeQaStream(
  payload: CreateQaAnswerRequest,
  options: StreamQaAnswerOptions,
): Promise<StreamQaAnswerResult> {
  let capturedAnswerId: string | null = null
  let streamedText = ''
  let terminalEvent: 'done' | 'error' | null = null
  let recoveredAfterDisconnect = false

  const headers: Record<string, string> = {}
  if (options.idempotencyKey?.trim()) {
    headers['Idempotency-Key'] = options.idempotencyKey.trim()
  }

  const recordAnswerId = (candidate: string | null | undefined) => {
    if (candidate && !capturedAnswerId) {
      capturedAnswerId = candidate
      options.onAnswerId?.(candidate)
    }
  }

  const fetchAnswer = options.fetchAnswerImpl ?? fetchKnowledgeQaAnswer

  try {
    await streamSsePost({
      path: '/api/v1/knowledge/answers',
      body: payload,
      token: options.token,
      headers,
      signal: options.signal,
      fetchImpl: options.fetchImpl,
      onResponseHeaders: (respHeaders) => {
        recordAnswerId(extractAnswerIdFromLocation(respHeaders.get('Location')))
      },
      onEvent: (event) => {
        const record =
          event.data && typeof event.data === 'object'
            ? (event.data as Record<string, unknown>)
            : null
        if (record && typeof record.answerId === 'string') {
          recordAnswerId(record.answerId)
        }
        if (event.event === 'delta' && record && typeof record.content === 'string') {
          streamedText += record.content
          options.onDelta?.(record.content, streamedText)
        } else if (event.event === 'done') {
          terminalEvent = 'done'
          options.onTerminalEvent?.(event)
        } else if (event.event === 'error') {
          terminalEvent = 'error'
          options.onTerminalEvent?.(event)
        }
      },
    })
  } catch (err) {
    if (capturedAnswerId && !options.signal?.aborted) {
      recoveredAfterDisconnect = true
      const recovered = await fetchAnswer(capturedAnswerId)
      return {
        answer: recovered,
        answerId: capturedAnswerId,
        streamedText: streamedText || recovered.answerText,
        recoveredAfterDisconnect,
        terminalEvent,
      }
    }
    throw err
  }

  if (!capturedAnswerId) {
    throw new Error('服务端未返回可恢复的回答标识（Location / answerId）')
  }

  const answer = await fetchAnswer(capturedAnswerId)
  return {
    answer,
    answerId: capturedAnswerId,
    streamedText: streamedText || answer.answerText,
    recoveredAfterDisconnect,
    terminalEvent,
  }
}
