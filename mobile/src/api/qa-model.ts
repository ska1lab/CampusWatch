import type { SseEvent, SseUsage } from './sse-parser'
import { createPureTsUtf8Decoder, createSseFrameParser } from './sse-parser'

export type QaContextType = 'GENERAL' | 'INCIDENT' | 'REPORT'
export type QaAnswerStatus
  = | 'ANSWERED'
    | 'NEEDS_CLARIFICATION'
    | 'INSUFFICIENT_EVIDENCE'
    | 'CONFLICT'
    | 'FAILED'
export type QaClaimEvidenceStatus = 'SUPPORTED' | 'UNSUPPORTED' | 'CONFLICTING'

export interface CreateQaAnswerPayload {
  question: string
  campusId?: string | null
  contextType?: QaContextType
  contextId?: string | null
  parentAnswerId?: string | null
  supplementFacts?: Record<string, string>
  topK?: number
}

export interface QaClaimItem {
  claimNo: number
  statement: string
  supported: boolean
  evidenceStatus: QaClaimEvidenceStatus
  citationIds: string[]
}

export interface QaCitationItem {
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

export interface QaMissingFactItem {
  field: string
  label: string
  prompt: string
  required: boolean
}

export interface QaConflictGroupItem {
  topic: string
  sideALabel: string
  sideBLabel: string
  clauseVersionIds: string[]
}

export interface QaResolutionItem {
  resolutionId: string
  answerId: string
  adminId: string
  adminDisplayName: string
  adoptedClauseVersionIds: string[]
  reason: string
  decidedAt: string
}

export interface QaAnswerDetail {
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
  claims: QaClaimItem[]
  citations: QaCitationItem[]
  missingFacts: QaMissingFactItem[]
  conflictSummary: string | null
  conflictGroups: QaConflictGroupItem[]
  resolutions: QaResolutionItem[]
  modelName: string
  promptVersion: string
  usage: {
    promptTokens: number
    completionTokens: number
  }
  errorCode: string | null
  errorMessage: string | null
  createdAt: string
}

export interface MobileQaPreset {
  key: string
  label: string
  question: string
  omitCampus: boolean
}

export const MOBILE_QA_PRESETS: MobileQaPreset[] = [
  {
    key: 'R_RAIN',
    label: 'R雨 · 暴雨积水与定级',
    question: '东门地下通道暴雨积水该如何处置？暴雨预警颜色能直接替代事件风险等级吗？',
    omitCampus: false,
  },
  {
    key: 'R_FIRE_MISSING',
    label: 'R火 · 缺校区追问',
    question: '教学楼闻到焦糊烟味但地点不明，不知道哪栋楼，现在怎么处置？',
    omitCampus: true,
  },
  {
    key: 'R_FIRE_GAP',
    label: 'R火 · 无依据缺口',
    question: '校园无人机航拍申请需要提前几天报备审批？',
    omitCampus: false,
  },
  {
    key: 'R_FIRE_CONFLICT',
    label: 'R火 · 条款冲突对照',
    question: '东校区教学实验楼闻到焦糊味但尚未确认明火，是否应立即切断楼宇总电源？',
    omitCampus: false,
  },
]

const VALID_CONTEXT_TYPES = new Set<QaContextType>(['GENERAL', 'INCIDENT', 'REPORT'])
const VALID_ANSWER_STATUSES = new Set<QaAnswerStatus>([
  'ANSWERED',
  'NEEDS_CLARIFICATION',
  'INSUFFICIENT_EVIDENCE',
  'CONFLICT',
  'FAILED',
])
const VALID_EVIDENCE_STATUSES = new Set<QaClaimEvidenceStatus>([
  'SUPPORTED',
  'UNSUPPORTED',
  'CONFLICTING',
])

function isRecord(value: unknown): value is Record<string, unknown> {
  return Boolean(value) && typeof value === 'object'
}

export function extractAnswerIdFromLocation(location: string | null | undefined): string | null {
  if (!location) {
    return null
  }
  const match = location.match(/\/api\/v1\/knowledge\/answers\/([0-9a-fA-F-]{36})/)
  return match?.[1] ?? null
}

export function findHeaderCaseInsensitive(
  headers: Record<string, unknown> | undefined | null,
  targetName: string,
): string | null {
  if (!headers) {
    return null
  }
  const lowered = targetName.toLowerCase()
  for (const [k, v] of Object.entries(headers)) {
    if (k.toLowerCase() === lowered && typeof v === 'string') {
      return v
    }
  }
  return null
}

export function generateMobileQaIdempotencyKey(prefix = 'm-qa'): string {
  const rand = Math.random().toString(16).slice(2, 10)
  return `${prefix}-${Date.now()}-${rand}`.slice(0, 128)
}

export function buildQaClauseDetailUrl(clauseVersionId: string, campusId?: string | null): string {
  const campusParam = campusId ? `&campusId=${encodeURIComponent(campusId)}` : ''
  return `/pages/knowledge/clause?clauseVersionId=${encodeURIComponent(clauseVersionId)}${campusParam}`
}

export function buildQaRequestBody(payload: CreateQaAnswerPayload): Record<string, unknown> {
  const body: Record<string, unknown> = {
    question: payload.question.trim(),
    contextType: payload.contextType ?? 'GENERAL',
    topK: payload.topK ?? 6,
  }
  if (payload.campusId) {
    body.campusId = payload.campusId
  }
  if (payload.contextId) {
    body.contextId = payload.contextId
  }
  if (payload.parentAnswerId) {
    body.parentAnswerId = payload.parentAnswerId
  }
  if (payload.supplementFacts && Object.keys(payload.supplementFacts).length > 0) {
    body.supplementFacts = payload.supplementFacts
  }
  return body
}

export interface QaStatusMeta {
  label: string
  tagType: 'success' | 'warning' | 'danger' | 'primary' | 'default'
}

export function formatQaStatusMeta(status: QaAnswerStatus): QaStatusMeta {
  switch (status) {
    case 'ANSWERED':
      return { label: '有据回答', tagType: 'success' }
    case 'NEEDS_CLARIFICATION':
      return { label: '缺必要事实 · 待追问', tagType: 'warning' }
    case 'INSUFFICIENT_EVIDENCE':
      return { label: '无适用依据 · 证据缺口', tagType: 'primary' }
    case 'CONFLICT':
      return { label: '有效条款冲突 · 并列来源', tagType: 'danger' }
    case 'FAILED':
      return { label: '生成失败', tagType: 'danger' }
  }
}

export function parseQaAnswerResponse(raw: unknown): QaAnswerDetail {
  if (!isRecord(raw)) {
    throw new Error('Invalid QaAnswerDetail payload')
  }
  if (
    typeof raw.answerId !== 'string'
    || typeof raw.askerId !== 'string'
    || typeof raw.contextType !== 'string'
    || !VALID_CONTEXT_TYPES.has(raw.contextType as QaContextType)
    || !Array.isArray(raw.effectiveCampusIds)
    || typeof raw.question !== 'string'
    || typeof raw.retrievedAt !== 'string'
    || typeof raw.status !== 'string'
    || !VALID_ANSWER_STATUSES.has(raw.status as QaAnswerStatus)
    || typeof raw.answerText !== 'string'
    || !Array.isArray(raw.claims)
    || !Array.isArray(raw.citations)
    || !Array.isArray(raw.missingFacts)
    || !Array.isArray(raw.conflictGroups)
    || !Array.isArray(raw.resolutions)
    || typeof raw.modelName !== 'string'
    || typeof raw.promptVersion !== 'string'
    || !isRecord(raw.usage)
    || typeof raw.createdAt !== 'string'
  ) {
    throw new Error('QaAnswerDetail does not match /api/v1/knowledge/answers contract')
  }

  const claims: QaClaimItem[] = raw.claims.map((entry) => {
    if (!isRecord(entry) || typeof entry.claimNo !== 'number' || typeof entry.statement !== 'string') {
      throw new Error('Invalid QaClaimItem payload')
    }
    const evidenceStatus
      = typeof entry.evidenceStatus === 'string'
        && VALID_EVIDENCE_STATUSES.has(entry.evidenceStatus as QaClaimEvidenceStatus)
        ? (entry.evidenceStatus as QaClaimEvidenceStatus)
        : 'SUPPORTED'
    return {
      claimNo: entry.claimNo,
      statement: entry.statement,
      supported: Boolean(entry.supported),
      evidenceStatus,
      citationIds: Array.isArray(entry.citationIds)
        ? entry.citationIds.filter((v): v is string => typeof v === 'string')
        : [],
    }
  })

  const citations: QaCitationItem[] = raw.citations.map((entry) => {
    if (
      !isRecord(entry)
      || typeof entry.citationId !== 'string'
      || typeof entry.claimNo !== 'number'
      || typeof entry.chunkId !== 'string'
      || typeof entry.clauseVersionId !== 'string'
      || typeof entry.clauseId !== 'string'
      || typeof entry.clauseKey !== 'string'
      || typeof entry.versionId !== 'string'
      || typeof entry.edition !== 'string'
      || typeof entry.sourceId !== 'string'
      || typeof entry.sourceCode !== 'string'
      || typeof entry.sourceTitle !== 'string'
      || typeof entry.publisher !== 'string'
      || typeof entry.locator !== 'string'
      || typeof entry.clauseTitle !== 'string'
      || typeof entry.quotedRange !== 'string'
      || typeof entry.startOffset !== 'number'
      || typeof entry.endOffset !== 'number'
      || typeof entry.quotedText !== 'string'
      || typeof entry.score !== 'number'
    ) {
      throw new Error('Invalid QaCitationItem payload')
    }
    return {
      citationId: entry.citationId,
      claimNo: entry.claimNo,
      chunkId: entry.chunkId,
      clauseVersionId: entry.clauseVersionId,
      clauseId: entry.clauseId,
      clauseKey: entry.clauseKey,
      versionId: entry.versionId,
      edition: entry.edition,
      sourceId: entry.sourceId,
      sourceCode: entry.sourceCode,
      sourceTitle: entry.sourceTitle,
      publisher: entry.publisher,
      locator: entry.locator,
      clauseTitle: entry.clauseTitle,
      quotedRange: entry.quotedRange,
      startOffset: entry.startOffset,
      endOffset: entry.endOffset,
      quotedText: entry.quotedText,
      score: entry.score,
      conflictSide: typeof entry.conflictSide === 'string' ? entry.conflictSide : null,
    }
  })

  const missingFacts: QaMissingFactItem[] = raw.missingFacts.map((entry) => {
    if (
      !isRecord(entry)
      || typeof entry.field !== 'string'
      || typeof entry.label !== 'string'
      || typeof entry.prompt !== 'string'
    ) {
      throw new Error('Invalid QaMissingFactItem payload')
    }
    return {
      field: entry.field,
      label: entry.label,
      prompt: entry.prompt,
      required: entry.required !== false,
    }
  })

  const conflictGroups: QaConflictGroupItem[] = raw.conflictGroups.map((entry) => {
    if (
      !isRecord(entry)
      || typeof entry.topic !== 'string'
      || typeof entry.sideALabel !== 'string'
      || typeof entry.sideBLabel !== 'string'
      || !Array.isArray(entry.clauseVersionIds)
    ) {
      throw new Error('Invalid QaConflictGroupItem payload')
    }
    return {
      topic: entry.topic,
      sideALabel: entry.sideALabel,
      sideBLabel: entry.sideBLabel,
      clauseVersionIds: entry.clauseVersionIds.filter((v): v is string => typeof v === 'string'),
    }
  })

  const resolutions: QaResolutionItem[] = raw.resolutions.map((entry) => {
    if (
      !isRecord(entry)
      || typeof entry.resolutionId !== 'string'
      || typeof entry.answerId !== 'string'
      || typeof entry.adminId !== 'string'
      || typeof entry.adminDisplayName !== 'string'
      || !Array.isArray(entry.adoptedClauseVersionIds)
      || typeof entry.reason !== 'string'
      || typeof entry.decidedAt !== 'string'
    ) {
      throw new Error('Invalid QaResolutionItem payload')
    }
    return {
      resolutionId: entry.resolutionId,
      answerId: entry.answerId,
      adminId: entry.adminId,
      adminDisplayName: entry.adminDisplayName,
      adoptedClauseVersionIds: entry.adoptedClauseVersionIds.filter(
        (v): v is string => typeof v === 'string',
      ),
      reason: entry.reason,
      decidedAt: entry.decidedAt,
    }
  })

  const supplementFacts: Record<string, string> = {}
  if (isRecord(raw.supplementFacts)) {
    for (const [k, v] of Object.entries(raw.supplementFacts)) {
      if (typeof v === 'string') {
        supplementFacts[k] = v
      }
    }
  }

  return {
    answerId: raw.answerId,
    askerId: raw.askerId,
    parentAnswerId: typeof raw.parentAnswerId === 'string' ? raw.parentAnswerId : null,
    contextType: raw.contextType as QaContextType,
    contextId: typeof raw.contextId === 'string' ? raw.contextId : null,
    campusId: typeof raw.campusId === 'string' ? raw.campusId : null,
    effectiveCampusIds: raw.effectiveCampusIds.filter((v): v is string => typeof v === 'string'),
    question: raw.question,
    supplementFacts,
    retrievedAt: raw.retrievedAt,
    status: raw.status as QaAnswerStatus,
    answerText: raw.answerText,
    claims,
    citations,
    missingFacts,
    conflictSummary: typeof raw.conflictSummary === 'string' ? raw.conflictSummary : null,
    conflictGroups,
    resolutions,
    modelName: raw.modelName,
    promptVersion: raw.promptVersion,
    usage: {
      promptTokens: typeof raw.usage.promptTokens === 'number' ? raw.usage.promptTokens : 0,
      completionTokens:
        typeof raw.usage.completionTokens === 'number' ? raw.usage.completionTokens : 0,
    },
    errorCode: typeof raw.errorCode === 'string' ? raw.errorCode : null,
    errorMessage: typeof raw.errorMessage === 'string' ? raw.errorMessage : null,
    createdAt: raw.createdAt,
  }
}

export interface QaStreamSnapshot {
  answerId: string | null
  previewText: string
  terminalEvent: 'done' | 'error' | null
  terminalStatus: QaAnswerStatus | null
  replayed: boolean
  usage: SseUsage | null
  errorCode: string | null
  errorMessage: string | null
}

export interface QaStreamReducer {
  applyLocationHeader: (location: string | null | undefined) => void
  pushChunk: (chunk: Uint8Array | ArrayBuffer) => SseEvent[]
  flush: () => SseEvent[]
  getSnapshot: () => QaStreamSnapshot
}

/**
 * Pure TypeScript incremental SSE stream reducer using the zero-dependency UTF-8 decoder
 * so H5 (`fetch`) and WeChat Mini Program (`onChunkReceived` ArrayBuffer) share identical framing.
 */
export function createQaStreamReducer(): QaStreamReducer {
  const parser = createSseFrameParser({ decoder: createPureTsUtf8Decoder() })
  const state: QaStreamSnapshot = {
    answerId: null,
    previewText: '',
    terminalEvent: null,
    terminalStatus: null,
    replayed: false,
    usage: null,
    errorCode: null,
    errorMessage: null,
  }

  function applyEvents(events: SseEvent[]): SseEvent[] {
    for (const event of events) {
      const record = isRecord(event.data) ? event.data : null
      if (record && typeof record.answerId === 'string' && !state.answerId) {
        state.answerId = record.answerId
      }
      if (event.event === 'delta' && record && typeof record.content === 'string') {
        state.previewText += record.content
      }
      else if (event.event === 'done' && record) {
        state.terminalEvent = 'done'
        if (
          typeof record.status === 'string'
          && VALID_ANSWER_STATUSES.has(record.status as QaAnswerStatus)
        ) {
          state.terminalStatus = record.status as QaAnswerStatus
        }
        state.replayed = Boolean(record.replayed)
        if (isRecord(record.usage)) {
          state.usage = record.usage as SseUsage
        }
      }
      else if (event.event === 'error' && record) {
        state.terminalEvent = 'error'
        state.terminalStatus = 'FAILED'
        state.errorCode = typeof record.code === 'string' ? record.code : 'LLM_PROVIDER_ERROR'
        state.errorMessage = typeof record.message === 'string' ? record.message : '模型生成失败'
      }
    }
    return events
  }

  return {
    applyLocationHeader(location: string | null | undefined) {
      const id = extractAnswerIdFromLocation(location)
      if (id && !state.answerId) {
        state.answerId = id
      }
    },
    pushChunk(chunk: Uint8Array | ArrayBuffer): SseEvent[] {
      return applyEvents(parser.pushBytes(chunk))
    },
    flush(): SseEvent[] {
      return applyEvents(parser.flush())
    },
    getSnapshot(): QaStreamSnapshot {
      return { ...state }
    },
  }
}
