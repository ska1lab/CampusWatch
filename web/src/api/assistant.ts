import { http } from '@/api/http'
import type { TaskFeedback } from '@/api/closure'
import { streamSsePost } from '@/api/sse'
import type { SseEvent } from '@/api/sse-parser'

export type AssistantContextType = 'INCIDENT' | 'REPORT'
export type AssistantRunMode =
  | 'INCIDENT_TRIAGE'
  | 'DRAFT_NOTICE'
  | 'DRAFT_TASKS'
  | 'REPORT_FOLLOW_UP'
export type AssistantRunStatus = 'COMPLETED' | 'NEEDS_CLARIFICATION' | 'FAILED'
export type DraftActionType =
  | 'PUBLISH_NOTICE'
  | 'SET_RISK_LEVEL'
  | 'DISPATCH_TASKS'
  | 'CANCEL_TASK'
  | 'CANCEL_AND_WAIVE'
  | 'CLOSE_INCIDENT'
export type DraftOrigin = 'MANUAL' | 'ASSISTANT'
export type DraftStatus = 'DRAFT' | 'CONFIRMED' | 'EXECUTED' | 'DISMISSED'
export type TaskStatus = 'ASSIGNED' | 'IN_PROGRESS' | 'SUBMITTED' | 'ACCEPTED' | 'CANCELLED'

export interface CampusResponder {
  accountId: string
  login: string
  displayName: string
  homeCampusId: string
  active: boolean
}

export interface CampusResponderListResponse {
  campusId: string
  campusCode: string
  campusName: string
  directoryVersion: number
  items: CampusResponder[]
}

export interface CreateAssistantRunRequest {
  contextType: AssistantContextType
  contextId: string
  mode: AssistantRunMode
  instruction?: string
  parentRunId?: string | null
  supplementFacts?: Record<string, string>
}

export interface AssistantMissingFact {
  field: string
  label: string
  prompt: string
  required: boolean
}

export interface AssistantVerifiedMaterial {
  kind: string
  refId: string
  title: string
  excerpt: string
}

export interface AssistantToolCall {
  sequence: number
  toolName: string
  sanitizedArgs: Record<string, unknown>
  outcome: 'SUCCEEDED' | 'FAILED'
  resultSummary: Record<string, unknown>
  errorCode: string | null
  errorMessage: string | null
  occurredAt: string
}

export interface AssistantUsage {
  promptTokens: number
  completionTokens: number
}

export interface AssistantRunResponse {
  runId: string
  actorId: string
  parentRunId: string | null
  contextType: AssistantContextType
  contextId: string
  campusId: string
  mode: AssistantRunMode
  status: AssistantRunStatus
  summaryText: string
  missingFacts: AssistantMissingFact[]
  verifiedMaterials: AssistantVerifiedMaterial[]
  toolCalls: AssistantToolCall[]
  generatedDraftIds: string[]
  modelName: string
  promptVersion: string
  usage: AssistantUsage
  failureStep: string | null
  errorCode: string | null
  errorMessage: string | null
  createdAt: string
  completedAt: string
}

export interface DraftCitationInput {
  clauseVersionId: string
  isCritical?: boolean
  supportedStatement: string
}

export interface DraftCitation {
  citationId: string
  clauseVersionId: string
  clauseId: string
  recordedMaterialRevision: number
  currentMaterialRevision: number | null
  isCritical: boolean
  validNow: boolean
  invalidReason: string | null
  supportedStatement: string
  locator: string
  edition: string
  sourceTitle: string
}

export interface TaskDraftItem {
  itemId: string
  mode: 'NEW' | 'REASSIGN' | 'REPLACE'
  title: string
  requirementDescription: string
  required: boolean
  assigneeId: string
  acceptanceCriteria: string
  targetTaskId?: string | null
  expectedTaskVersion?: number | null
  reason?: string | null
}

export interface TaskDispatchDraftPayload {
  note?: string | null
  items: TaskDraftItem[]
}

export interface ActionDraftSummary {
  draftId: string
  sourceRunId: string | null
  origin: DraftOrigin
  actionType: DraftActionType
  targetRef: string
  status: DraftStatus
  currentRevisionNo: number
  authorId: string
  titleSummary: string
  citationCount: number
  hasInvalidCriticalCitations: boolean
  createdAt: string
  updatedAt: string
}

export interface ActionDraftListResponse {
  page: number
  size: number
  total: number
  items: ActionDraftSummary[]
}

export interface ActionDraftConfirmation {
  confirmationId: string
  actorId: string
  actionType: DraftActionType
  targetRef: string
  expectedTargetVersion: number
  draftId: string
  revisionNo: number
  reviewedDigest: string
  audienceDigest: string | null
  confirmedAt: string
  status: 'PENDING' | 'EXECUTED' | 'STALE'
  staleReasons: string[]
  selectedItemIds?: string[]
  receipt: {
    receiptId: string
    operation: string
    idempotencyKey: string
    confirmationId: string | null
    resultRef: string
    executedAt: string
    responseSummary: Record<string, unknown>
  } | null
}

export interface ActionDraftDetail {
  draftId: string
  origin: DraftOrigin
  actionType: DraftActionType
  targetRef: string
  status: DraftStatus
  currentRevisionNo: number
  authorId: string
  createdAt: string
  updatedAt: string
  currentPayload: unknown
  revisions: Array<{
    revisionNo: number
    editorId: string
    editReason: string | null
    createdAt: string
    payload: unknown
  }>
  latestConfirmation: ActionDraftConfirmation | null
  sourceRunId: string | null
  dismissedBy: string | null
  dismissedAt: string | null
  dismissReason: string | null
  citations: DraftCitation[]
  hasInvalidCriticalCitations: boolean
  eligibleResponders: CampusResponder[] | null
}

export interface TaskSummary {
  taskId: string
  incidentId: string
  requirementId: string
  campusId: string
  campusCode: string
  campusName: string
  incidentLocationSummary: string | null
  incidentPhase: string
  incidentRisk: string | null
  title: string
  requirementDescription: string
  required: boolean
  currentAssigneeId: string
  currentAssigneeLogin: string
  currentAssigneeName: string
  status: TaskStatus
  acceptanceCriteria: string
  sourceDraftItemId: string
  dispatchConfirmationId: string
  dispatchedAt: string
  version: number
  assignmentVersion?: number
  cancelConfirmationId?: string | null
  replacesTaskId?: string | null
}

export interface TaskListResponse {
  page: number
  size: number
  total: number
  items: TaskSummary[]
}

export interface ExecuteTaskDispatchResponse {
  replayed: boolean
  receiptId: string
  confirmationId: string
  incidentId: string
  incidentPhase: string
  incidentVersion: number
  dispatchedAt: string
  tasks: TaskSummary[]
}

export interface TaskBasisCitation {
  clauseVersionId: string
  clauseId: string
  recordedMaterialRevision: number
  isCritical: boolean
  supportedStatement: string
  locator: string
  edition: string
  sourceTitle: string
}

export interface TaskDetailResponse {
  taskId: string
  incidentId: string
  requirementId: string
  campusId: string
  campusCode: string
  campusName: string
  title: string
  requirementDescription: string
  required: boolean
  currentAssigneeId: string
  currentAssigneeLogin: string
  currentAssigneeName: string
  status: TaskStatus
  acceptanceCriteria: string
  sourceDraftItemId: string
  dispatchConfirmationId: string
  dispatchedBy: string
  dispatchedByName: string
  dispatchedAt: string
  version: number
  incidentSummary: {
    incidentId: string
    campusId: string
    campusCode: string
    campusName: string
    locationSummary: string | null
    phase: string
    currentRisk: string | null
    primaryWarningTitle: string | null
    acceptedAt: string | null
  }
  attachments: Array<{
    fileId: string
    originalFilename: string
    mediaType: string
    size: number
    createdAt: string
  }>
  basisCitations: TaskBasisCitation[]
  assignmentVersion?: number
  cancelConfirmationId?: string | null
  replacesTaskId?: string | null
  requirementWaived?: boolean
  requirementWaivedAt?: string | null
  requirementWaiverReason?: string | null
  feedbacks?: TaskFeedback[]
}

export function generateAssistantIdempotencyKey(prefix = 's06'): string {
  const randomPart =
    typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
      ? crypto.randomUUID()
      : `${Date.now()}-${Math.random().toString(16).slice(2, 10)}`
  return `${prefix}-${randomPart}`.slice(0, 128)
}

export function extractRunIdFromLocation(location: string | null | undefined): string | null {
  if (!location) {
    return null
  }
  const match = location.match(/\/api\/v1\/assistant\/runs\/([0-9a-fA-F-]{36})/)
  return match?.[1] ?? null
}

export async function fetchCampusResponders(
  campusId: string,
): Promise<CampusResponderListResponse> {
  const { data } = await http.get<CampusResponderListResponse>(
    `/api/v1/campuses/${encodeURIComponent(campusId)}/responders`,
  )
  return data
}

export async function runAssistantJson(
  payload: CreateAssistantRunRequest,
  idempotencyKey?: string,
): Promise<AssistantRunResponse> {
  const headers: Record<string, string> = { Accept: 'application/json' }
  if (idempotencyKey?.trim()) {
    headers['Idempotency-Key'] = idempotencyKey.trim()
  }
  const { data } = await http.post<AssistantRunResponse>('/api/v1/assistant/runs', payload, {
    headers,
  })
  return data
}

export async function fetchAssistantRun(runId: string): Promise<AssistantRunResponse> {
  const { data } = await http.get<AssistantRunResponse>(
    `/api/v1/assistant/runs/${encodeURIComponent(runId)}`,
  )
  return data
}

export interface StreamAssistantRunOptions {
  token: string | null
  idempotencyKey?: string
  signal?: AbortSignal
  fetchImpl?: typeof fetch
  fetchRunImpl?: (runId: string) => Promise<AssistantRunResponse>
  onRunId?: (runId: string) => void
  onDelta?: (chunk: string, accumulated: string) => void
  onTerminalEvent?: (event: SseEvent) => void
}

export interface StreamAssistantRunResult {
  run: AssistantRunResponse
  runId: string
  streamedText: string
  recoveredAfterDisconnect: boolean
  terminalEvent: 'done' | 'error' | null
}

export async function runAssistantStream(
  payload: CreateAssistantRunRequest,
  options: StreamAssistantRunOptions,
): Promise<StreamAssistantRunResult> {
  let capturedRunId: string | null = null
  let streamedText = ''
  let terminalEvent: 'done' | 'error' | null = null
  let recoveredAfterDisconnect = false

  const headers: Record<string, string> = {}
  if (options.idempotencyKey?.trim()) {
    headers['Idempotency-Key'] = options.idempotencyKey.trim()
  }

  const recordRunId = (candidate: string | null | undefined) => {
    if (candidate && !capturedRunId) {
      capturedRunId = candidate
      options.onRunId?.(candidate)
    }
  }

  const fetchRun = options.fetchRunImpl ?? fetchAssistantRun

  try {
    await streamSsePost({
      path: '/api/v1/assistant/runs',
      body: payload,
      token: options.token,
      headers,
      signal: options.signal,
      fetchImpl: options.fetchImpl,
      onResponseHeaders: (respHeaders) => {
        recordRunId(extractRunIdFromLocation(respHeaders.get('Location')))
      },
      onEvent: (event) => {
        const record =
          event.data && typeof event.data === 'object'
            ? (event.data as Record<string, unknown>)
            : null
        if (record && typeof record.runId === 'string') {
          recordRunId(record.runId)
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
    if (capturedRunId && !options.signal?.aborted) {
      recoveredAfterDisconnect = true
      const recovered = await fetchRun(capturedRunId)
      return {
        run: recovered,
        runId: capturedRunId,
        streamedText: streamedText || recovered.summaryText,
        recoveredAfterDisconnect,
        terminalEvent,
      }
    }
    throw err
  }

  if (!capturedRunId) {
    throw new Error('服务端未返回可恢复的智能体运行标识（Location / runId）')
  }

  const run = await fetchRun(capturedRunId)
  return {
    run,
    runId: capturedRunId,
    streamedText: streamedText || run.summaryText,
    recoveredAfterDisconnect,
    terminalEvent,
  }
}

export async function fetchActionDrafts(params?: {
  actionType?: DraftActionType
  status?: DraftStatus
  origin?: DraftOrigin
  targetRef?: string
  campusId?: string
  page?: number
  size?: number
}): Promise<ActionDraftListResponse> {
  const { data } = await http.get<ActionDraftListResponse>('/api/v1/action-drafts', { params })
  return data
}

export async function fetchActionDraftDetail(draftId: string): Promise<ActionDraftDetail> {
  const { data } = await http.get<ActionDraftDetail>(
    `/api/v1/action-drafts/${encodeURIComponent(draftId)}`,
  )
  return data
}

export async function createTaskDispatchDraft(
  incidentId: string,
  payload: TaskDispatchDraftPayload,
  editReason?: string,
  citations?: DraftCitationInput[],
  idempotencyKey?: string,
): Promise<ActionDraftDetail> {
  const headers: Record<string, string> = {}
  if (idempotencyKey?.trim()) {
    headers['Idempotency-Key'] = idempotencyKey.trim()
  }
  const { data } = await http.post<ActionDraftDetail>(
    '/api/v1/action-drafts',
    {
      actionType: 'DISPATCH_TASKS',
      targetRef: incidentId,
      payload,
      editReason,
      citations,
    },
    { headers },
  )
  return data
}

export async function reviseTaskDispatchDraft(
  draftId: string,
  expectedRevisionNo: number,
  payload: TaskDispatchDraftPayload,
  editReason?: string,
  citations?: DraftCitationInput[],
): Promise<ActionDraftDetail> {
  const { data } = await http.post<ActionDraftDetail>(
    `/api/v1/action-drafts/${encodeURIComponent(draftId)}/revisions`,
    {
      expectedRevisionNo,
      editReason,
      payload,
      citations,
    },
  )
  return data
}

export async function dismissActionDraft(
  draftId: string,
  expectedRevisionNo: number,
  reason: string,
): Promise<ActionDraftDetail> {
  const { data } = await http.post<ActionDraftDetail>(
    `/api/v1/action-drafts/${encodeURIComponent(draftId)}/dismissals`,
    {
      expectedRevisionNo,
      reason,
    },
  )
  return data
}

export async function confirmTaskDispatchDraft(
  draftId: string,
  revisionNo: number,
  expectedTargetVersion: number,
  selectedItemIds: string[],
  idempotencyKey?: string,
): Promise<ActionDraftConfirmation> {
  const headers: Record<string, string> = {}
  if (idempotencyKey?.trim()) {
    headers['Idempotency-Key'] = idempotencyKey.trim()
  }
  const { data } = await http.post<ActionDraftConfirmation>(
    `/api/v1/action-drafts/${encodeURIComponent(draftId)}/confirmations`,
    {
      revisionNo,
      expectedTargetVersion,
      selectedItemIds,
    },
    { headers },
  )
  return data
}

export async function executeIncidentTaskDispatch(
  incidentId: string,
  confirmationId: string,
  expectedIncidentVersion: number,
  idempotencyKey: string,
): Promise<ExecuteTaskDispatchResponse> {
  const { data } = await http.post<ExecuteTaskDispatchResponse>(
    `/api/v1/incidents/${encodeURIComponent(incidentId)}/dispatches`,
    {
      confirmationId,
      expectedIncidentVersion,
    },
    {
      headers: {
        'Idempotency-Key': idempotencyKey,
      },
    },
  )
  return data
}

export async function fetchTasks(params?: {
  incidentId?: string
  campusId?: string
  assigneeId?: string
  status?: TaskStatus
  page?: number
  size?: number
}): Promise<TaskListResponse> {
  const { data } = await http.get<TaskListResponse>('/api/v1/tasks', { params })
  return data
}

export async function fetchTaskDetail(taskId: string): Promise<TaskDetailResponse> {
  const { data } = await http.get<TaskDetailResponse>(
    `/api/v1/tasks/${encodeURIComponent(taskId)}`,
  )
  return data
}
