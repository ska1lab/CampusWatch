import type { SseEvent } from './sse-parser'
import { createPureTsUtf8Decoder, createSseFrameParser } from './sse-parser'

export type MobileAssistantRunMode
  = | 'INCIDENT_TRIAGE'
    | 'DRAFT_NOTICE'
    | 'DRAFT_TASKS'
    | 'REPORT_FOLLOW_UP'
export type MobileAssistantRunStatus = 'COMPLETED' | 'NEEDS_CLARIFICATION' | 'FAILED'

export interface MobileAssistantMissingFact {
  field: string
  label: string
  prompt: string
  required: boolean
}

export interface MobileAssistantVerifiedMaterial {
  kind: string
  refId: string
  title: string
  excerpt: string
}

export interface MobileAssistantToolCall {
  sequence: number
  toolName: string
  outcome: 'SUCCEEDED' | 'FAILED'
  errorCode: string | null
  errorMessage: string | null
  occurredAt: string
}

export interface MobileAssistantRunDetail {
  runId: string
  actorId: string
  parentRunId: string | null
  contextType: 'INCIDENT' | 'REPORT'
  contextId: string
  campusId: string
  mode: MobileAssistantRunMode
  status: MobileAssistantRunStatus
  summaryText: string
  missingFacts: MobileAssistantMissingFact[]
  verifiedMaterials: MobileAssistantVerifiedMaterial[]
  toolCalls: MobileAssistantToolCall[]
  generatedDraftIds: string[]
  modelName: string
  promptVersion: string
  failureStep: string | null
  errorCode: string | null
  errorMessage: string | null
  createdAt: string
  completedAt: string
}

export interface CreateReportFollowUpPayload {
  reportId: string
  instruction?: string
  parentRunId?: string | null
  supplementFacts?: Record<string, string>
}

export interface AssistantStreamSnapshot {
  runId: string | null
  previewText: string
  terminalEvent: 'done' | 'error' | null
  errorCode: string | null
  errorMessage: string | null
  failureStep: string | null
  replayed: boolean
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

function asString(value: unknown, fallback = ''): string {
  return typeof value === 'string' ? value : fallback
}

function asNullableString(value: unknown): string | null {
  return typeof value === 'string' ? value : null
}

export function extractRunIdFromLocation(location: string | null | undefined): string | null {
  if (!location) {
    return null
  }
  const match = location.match(/\/api\/v1\/assistant\/runs\/([0-9a-fA-F-]{36})/)
  return match?.[1] ?? null
}

export function buildReportFollowUpRequestBody(
  payload: CreateReportFollowUpPayload,
): Record<string, unknown> {
  const body: Record<string, unknown> = {
    contextType: 'REPORT',
    contextId: payload.reportId,
    mode: 'REPORT_FOLLOW_UP',
    instruction: payload.instruction?.trim() || '',
  }
  if (payload.parentRunId) {
    body.parentRunId = payload.parentRunId
  }
  if (payload.supplementFacts && Object.keys(payload.supplementFacts).length > 0) {
    body.supplementFacts = payload.supplementFacts
  }
  return body
}

export function parseAssistantRunResponse(raw: unknown): MobileAssistantRunDetail {
  if (!isRecord(raw) || typeof raw.runId !== 'string') {
    throw new Error('智能体运行响应不符合契约')
  }
  const missingFacts = Array.isArray(raw.missingFacts)
    ? raw.missingFacts
        .filter(isRecord)
        .map(m => ({
          field: asString(m.field),
          label: asString(m.label),
          prompt: asString(m.prompt),
          required: Boolean(m.required),
        }))
    : []
  const verifiedMaterials = Array.isArray(raw.verifiedMaterials)
    ? raw.verifiedMaterials
        .filter(isRecord)
        .map(m => ({
          kind: asString(m.kind),
          refId: asString(m.refId),
          title: asString(m.title),
          excerpt: asString(m.excerpt),
        }))
    : []
  const toolCalls = Array.isArray(raw.toolCalls)
    ? raw.toolCalls
        .filter(isRecord)
        .map(tc => ({
          sequence: typeof tc.sequence === 'number' ? tc.sequence : 1,
          toolName: asString(tc.toolName),
          outcome: (tc.outcome === 'FAILED' ? 'FAILED' : 'SUCCEEDED') as 'SUCCEEDED' | 'FAILED',
          errorCode: asNullableString(tc.errorCode),
          errorMessage: asNullableString(tc.errorMessage),
          occurredAt: asString(tc.occurredAt),
        }))
    : []
  const generatedDraftIds = Array.isArray(raw.generatedDraftIds)
    ? raw.generatedDraftIds.filter((id): id is string => typeof id === 'string')
    : []

  return {
    runId: raw.runId,
    actorId: asString(raw.actorId),
    parentRunId: asNullableString(raw.parentRunId),
    contextType: raw.contextType === 'INCIDENT' ? 'INCIDENT' : 'REPORT',
    contextId: asString(raw.contextId),
    campusId: asString(raw.campusId),
    mode: (asString(raw.mode, 'REPORT_FOLLOW_UP') as MobileAssistantRunMode),
    status: (asString(raw.status, 'COMPLETED') as MobileAssistantRunStatus),
    summaryText: asString(raw.summaryText),
    missingFacts,
    verifiedMaterials,
    toolCalls,
    generatedDraftIds,
    modelName: asString(raw.modelName),
    promptVersion: asString(raw.promptVersion),
    failureStep: asNullableString(raw.failureStep),
    errorCode: asNullableString(raw.errorCode),
    errorMessage: asNullableString(raw.errorMessage),
    createdAt: asString(raw.createdAt),
    completedAt: asString(raw.completedAt),
  }
}

export function formatMissingFactsDraftReply(missingFacts: MobileAssistantMissingFact[]): string {
  return missingFacts.map(m => `${m.label}：`).join('\n')
}

export function createAssistantStreamReducer() {
  const parser = createSseFrameParser()
  const decoder = createPureTsUtf8Decoder()
  const state: AssistantStreamSnapshot = {
    runId: null,
    previewText: '',
    terminalEvent: null,
    errorCode: null,
    errorMessage: null,
    failureStep: null,
    replayed: false,
  }

  function applyEvent(event: SseEvent) {
    const data = isRecord(event.data) ? event.data : null
    if (data && typeof data.runId === 'string' && !state.runId) {
      state.runId = data.runId
    }
    if (event.event === 'delta' && data && typeof data.content === 'string') {
      state.previewText += data.content
    }
    else if (event.event === 'done') {
      state.terminalEvent = 'done'
      state.replayed = Boolean(data?.replayed)
    }
    else if (event.event === 'error') {
      state.terminalEvent = 'error'
      state.errorCode = asNullableString(data?.code)
      state.errorMessage = asNullableString(data?.message)
      state.failureStep = asNullableString(data?.failureStep)
    }
  }

  return {
    applyLocationHeader(location: string | null | undefined) {
      const id = extractRunIdFromLocation(location)
      if (id && !state.runId) {
        state.runId = id
      }
    },
    pushChunk(chunk: Uint8Array | ArrayBuffer): SseEvent[] {
      const bytes = chunk instanceof Uint8Array ? chunk : new Uint8Array(chunk)
      const decoded = decoder.decode(bytes)
      const events = parser.pushText(decoded)
      events.forEach(applyEvent)
      return events
    },
    flush(): SseEvent[] {
      const trailingText = decoder.flush()
      const events: SseEvent[] = []
      if (trailingText) {
        events.push(...parser.pushText(trailingText))
      }
      events.push(...parser.flush())
      events.forEach(applyEvent)
      return events
    },
    getSnapshot(): AssistantStreamSnapshot {
      return { ...state }
    },
  }
}
