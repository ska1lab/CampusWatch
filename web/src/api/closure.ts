import { http } from '@/api/http'
import type { ActionDraftConfirmation, ActionDraftDetail, TaskDetailResponse } from '@/api/assistant'
import type { IncidentSummary, ReportAttachment } from '@/api/incidents'

export type TaskFeedbackKind = 'PROGRESS' | 'FINAL_RESULT'
export type TaskReviewResult = 'ACCEPT' | 'REJECT'
export type TaskCancellationMode = 'CANCEL_TASK' | 'CANCEL_AND_WAIVE'
export type ClosureMode = 'NORMAL' | 'ZERO_TASK'

export interface TaskReview {
  reviewId: string
  taskId: string
  feedbackId: string
  adminId: string
  adminName: string
  result: TaskReviewResult
  reason: string | null
  reviewedAt: string
}

export interface TaskFeedback {
  feedbackId: string
  taskId: string
  authorId: string
  authorName: string
  kind: TaskFeedbackKind
  content: string
  assignmentVersion: number
  taskVersion: number
  submittedAt: string
  attachments: ReportAttachment[]
  review: TaskReview | null
}

export interface IncidentRequirement {
  requirementId: string
  incidentId: string
  description: string
  required: boolean
  waived: boolean
  waivedAt: string | null
  waiverReason: string | null
  waivedBy: string | null
  waivedByName: string | null
  waiverConfirmationId: string | null
  activeTaskId: string | null
  activeTaskStatus: string | null
  acceptedTaskId: string | null
}

export interface ClosureEvidenceRef {
  title: string
  summary: string
  refType?: string | null
  refId?: string | null
}

export interface IncidentClosure {
  incidentId: string
  mode: ClosureMode
  conclusion: string
  noTaskReason: string | null
  verifiedEvidenceRefs: ClosureEvidenceRef[]
  attachments: ReportAttachment[]
  confirmationId: string
  closedBy: string
  closedByName: string
  closedAt: string
  factCutoff: string
}

export interface IncidentClosureReadiness {
  canCloseNormal: boolean
  canCloseZeroTask: boolean
  normalBlockingReasons: string[]
  zeroTaskBlockingReasons: string[]
  totalTasks: number
  acceptedTasks: number
  cancelledTasks: number
  openTasks: number
  requiredRequirements: number
  satisfiedRequiredRequirements: number
  waivedRequiredRequirements: number
}

export interface ReviewTaskRequest {
  feedbackId: string
  result: TaskReviewResult
  reason?: string
  expectedTaskVersion: number
}

export interface ReviewTaskResponse {
  replayed: boolean
  review: TaskReview
  task: TaskDetailResponse
}

export interface TaskCancellationDraftPayload {
  incidentId: string
  expectedIncidentVersion: number
  reason: string
  waiverReason?: string | null
}

export interface ExecuteTaskCancellationRequest {
  mode: TaskCancellationMode
  confirmationId: string
  expectedIncidentVersion: number
  expectedTaskVersion: number
  waiverReason?: string | null
}

export interface ExecuteTaskCancellationResponse {
  replayed: boolean
  receiptId: string
  confirmationId: string
  mode: TaskCancellationMode
  incidentVersion: number
  cancelledAt: string
  task: TaskDetailResponse
  requirement: IncidentRequirement
}

export interface CloseIncidentDraftPayload {
  mode: ClosureMode
  conclusion: string
  noTaskReason?: string | null
  verifiedEvidenceRefs: ClosureEvidenceRef[]
  attachmentIds: string[]
}

export interface ExecuteIncidentClosureRequest {
  confirmationId: string
  expectedIncidentVersion: number
}

export interface ExecuteIncidentClosureResponse {
  replayed: boolean
  receiptId: string
  confirmationId: string
  closure: IncidentClosure
  incident: IncidentSummary
}

export interface IncidentTimelineEntry {
  factId: string
  domain: string
  kind: string
  sourceId: string
  sourceVersion: number
  ordinal: number
  actorId: string
  actorLogin: string
  actorName: string
  occurredAt: string
  fromState: string | null
  toState: string | null
  taskId: string | null
  confirmationId: string | null
  visibility: string
  summary: string
  details: Record<string, unknown>
}

export interface IncidentTimelineResponse {
  incidentId: string
  campusId: string
  campusCode: string
  campusName: string
  phase: string
  currentRisk: string | null
  version: number
  page: number
  size: number
  total: number
  items: IncidentTimelineEntry[]
}

export interface UploadedEvidenceFile {
  fileId: string
  originalFilename: string
  mediaType: string
  size: number
  purpose: string
}

export function generateClosureIdempotencyKey(prefix = 's07'): string {
  const randomPart =
    typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
      ? crypto.randomUUID()
      : `${Date.now()}-${Math.random().toString(16).slice(2, 10)}`
  return `${prefix}-${randomPart}`.slice(0, 128)
}

export async function reviewTask(
  taskId: string,
  payload: ReviewTaskRequest,
  idempotencyKey?: string,
): Promise<ReviewTaskResponse> {
  const headers = idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined
  const { data } = await http.post<ReviewTaskResponse>(
    `/api/v1/tasks/${encodeURIComponent(taskId)}/reviews`,
    payload,
    { headers },
  )
  return data
}

export async function createTaskCancellationDraft(
  mode: TaskCancellationMode,
  taskId: string,
  payload: TaskCancellationDraftPayload,
  editReason?: string,
  idempotencyKey?: string,
): Promise<ActionDraftDetail> {
  const headers = idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined
  const { data } = await http.post<ActionDraftDetail>(
    '/api/v1/action-drafts',
    {
      actionType: mode,
      targetRef: taskId,
      payload,
      editReason,
    },
    { headers },
  )
  return data
}

export async function confirmActionDraft(
  draftId: string,
  revisionNo: number,
  expectedTargetVersion: number,
  selectedItemIds?: string[],
  idempotencyKey?: string,
): Promise<ActionDraftConfirmation> {
  const headers = idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined
  const { data } = await http.post<ActionDraftConfirmation>(
    `/api/v1/action-drafts/${encodeURIComponent(draftId)}/confirmations`,
    {
      revisionNo,
      expectedTargetVersion,
      selectedItemIds: selectedItemIds ?? [],
    },
    { headers },
  )
  return data
}

export async function executeTaskCancellation(
  taskId: string,
  payload: ExecuteTaskCancellationRequest,
  idempotencyKey: string,
): Promise<ExecuteTaskCancellationResponse> {
  const { data } = await http.post<ExecuteTaskCancellationResponse>(
    `/api/v1/tasks/${encodeURIComponent(taskId)}/cancellations`,
    payload,
    {
      headers: {
        'Idempotency-Key': idempotencyKey,
      },
    },
  )
  return data
}

export async function uploadVerificationEvidence(
  file: File,
  idempotencyKey?: string,
): Promise<UploadedEvidenceFile> {
  const formData = new FormData()
  formData.append('file', file)
  formData.append('purpose', 'VERIFICATION_EVIDENCE')
  const headers: Record<string, string> = {}
  if (idempotencyKey) {
    headers['Idempotency-Key'] = idempotencyKey
  }
  const { data } = await http.post<UploadedEvidenceFile>('/api/v1/files', formData, { headers })
  return data
}

export async function createCloseIncidentDraft(
  incidentId: string,
  payload: CloseIncidentDraftPayload,
  editReason?: string,
  idempotencyKey?: string,
): Promise<ActionDraftDetail> {
  const headers = idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined
  const { data } = await http.post<ActionDraftDetail>(
    '/api/v1/action-drafts',
    {
      actionType: 'CLOSE_INCIDENT',
      targetRef: incidentId,
      payload,
      editReason,
    },
    { headers },
  )
  return data
}

export async function executeIncidentClosure(
  incidentId: string,
  payload: ExecuteIncidentClosureRequest,
  idempotencyKey: string,
): Promise<ExecuteIncidentClosureResponse> {
  const { data } = await http.post<ExecuteIncidentClosureResponse>(
    `/api/v1/incidents/${encodeURIComponent(incidentId)}/closures`,
    payload,
    {
      headers: {
        'Idempotency-Key': idempotencyKey,
      },
    },
  )
  return data
}

export async function fetchIncidentTimeline(
  incidentId: string,
  params?: { page?: number; size?: number },
): Promise<IncidentTimelineResponse> {
  const { data } = await http.get<IncidentTimelineResponse>(
    `/api/v1/incidents/${encodeURIComponent(incidentId)}/timeline`,
    { params },
  )
  return data
}
