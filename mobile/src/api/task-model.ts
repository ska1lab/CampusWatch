export type MobileTaskStatus = 'ASSIGNED' | 'IN_PROGRESS' | 'SUBMITTED' | 'ACCEPTED' | 'CANCELLED'
export type MobileTaskFeedbackKind = 'PROGRESS' | 'FINAL_RESULT'
export type MobileTaskReviewResult = 'ACCEPT' | 'REJECT'

export interface MobileTaskAttachment {
  fileId: string
  originalFilename: string
  mediaType: string
  size: number
  createdAt: string
}

export interface MobileTaskReview {
  reviewId: string
  taskId: string
  feedbackId: string
  adminId: string
  adminName: string
  result: MobileTaskReviewResult
  reason: string | null
  reviewedAt: string
}

export interface MobileTaskFeedback {
  feedbackId: string
  taskId: string
  authorId: string
  authorName: string
  kind: MobileTaskFeedbackKind
  content: string
  assignmentVersion: number
  taskVersion: number
  submittedAt: string
  attachments: MobileTaskAttachment[]
  review: MobileTaskReview | null
}

export interface MobileTaskSummary {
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
  status: MobileTaskStatus
  acceptanceCriteria: string
  sourceDraftItemId: string
  dispatchConfirmationId: string
  dispatchedAt: string
  version: number
  assignmentVersion: number
  cancelConfirmationId: string | null
  replacesTaskId: string | null
}

export interface MobileTaskListResponse {
  page: number
  size: number
  total: number
  items: MobileTaskSummary[]
}

export interface MobileTaskBasisCitation {
  clauseVersionId: string
  clauseId: string
  recordedMaterialRevision: number
  isCritical: boolean
  supportedStatement: string
  locator: string
  edition: string
  sourceTitle: string
}

export interface MobileTaskDetail {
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
  status: MobileTaskStatus
  acceptanceCriteria: string
  sourceDraftItemId: string
  dispatchConfirmationId: string
  dispatchedBy: string
  dispatchedByName: string
  dispatchedAt: string
  version: number
  assignmentVersion: number
  cancelConfirmationId: string | null
  replacesTaskId: string | null
  requirementWaived: boolean
  requirementWaivedAt: string | null
  requirementWaiverReason: string | null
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
  attachments: MobileTaskAttachment[]
  basisCitations: MobileTaskBasisCitation[]
  feedbacks: MobileTaskFeedback[]
}

export interface SubmitMobileTaskFeedbackInput {
  kind: MobileTaskFeedbackKind
  content: string
  expectedTaskVersion: number
  attachmentIds: string[]
}

export interface SubmitMobileTaskFeedbackResponse {
  replayed: boolean
  feedback: MobileTaskFeedback
  task: MobileTaskDetail
}

export interface TaskStatusBadge {
  label: string
  tagType: 'primary' | 'success' | 'warning' | 'danger' | 'default'
}

const VALID_STATUSES: MobileTaskStatus[] = [
  'ASSIGNED',
  'IN_PROGRESS',
  'SUBMITTED',
  'ACCEPTED',
  'CANCELLED',
]

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

function asString(value: unknown, fallback = ''): string {
  return typeof value === 'string' ? value : fallback
}

function asNullableString(value: unknown): string | null {
  return typeof value === 'string' ? value : null
}

function asNumber(value: unknown, fallback = 0): number {
  return typeof value === 'number' && Number.isFinite(value) ? value : fallback
}

function asTaskStatus(value: unknown): MobileTaskStatus {
  const s = asString(value)
  return VALID_STATUSES.includes(s as MobileTaskStatus) ? (s as MobileTaskStatus) : 'ASSIGNED'
}

function parseAttachments(raw: unknown): MobileTaskAttachment[] {
  if (!Array.isArray(raw)) {
    return []
  }
  return raw.filter(isRecord).map(a => ({
    fileId: asString(a.fileId),
    originalFilename: asString(a.originalFilename),
    mediaType: asString(a.mediaType),
    size: asNumber(a.size, 0),
    createdAt: asString(a.createdAt),
  }))
}

function parseReview(raw: unknown): MobileTaskReview | null {
  if (!isRecord(raw) || typeof raw.reviewId !== 'string') {
    return null
  }
  const result = raw.result === 'REJECT' ? 'REJECT' : 'ACCEPT'
  return {
    reviewId: raw.reviewId,
    taskId: asString(raw.taskId),
    feedbackId: asString(raw.feedbackId),
    adminId: asString(raw.adminId),
    adminName: asString(raw.adminName),
    result,
    reason: asNullableString(raw.reason),
    reviewedAt: asString(raw.reviewedAt),
  }
}

export function parseTaskFeedback(raw: unknown): MobileTaskFeedback {
  if (!isRecord(raw) || typeof raw.feedbackId !== 'string') {
    throw new Error('任务反馈项缺少 feedbackId')
  }
  const kind: MobileTaskFeedbackKind = raw.kind === 'FINAL_RESULT' ? 'FINAL_RESULT' : 'PROGRESS'
  return {
    feedbackId: raw.feedbackId,
    taskId: asString(raw.taskId),
    authorId: asString(raw.authorId),
    authorName: asString(raw.authorName),
    kind,
    content: asString(raw.content),
    assignmentVersion: asNumber(raw.assignmentVersion, 1),
    taskVersion: asNumber(raw.taskVersion, 1),
    submittedAt: asString(raw.submittedAt),
    attachments: parseAttachments(raw.attachments),
    review: parseReview(raw.review),
  }
}

function parseTaskSummary(raw: unknown): MobileTaskSummary {
  if (!isRecord(raw) || typeof raw.taskId !== 'string') {
    throw new Error('协同任务列表项缺少 taskId')
  }
  return {
    taskId: raw.taskId,
    incidentId: asString(raw.incidentId),
    requirementId: asString(raw.requirementId),
    campusId: asString(raw.campusId),
    campusCode: asString(raw.campusCode),
    campusName: asString(raw.campusName),
    incidentLocationSummary: asNullableString(raw.incidentLocationSummary),
    incidentPhase: asString(raw.incidentPhase),
    incidentRisk: asNullableString(raw.incidentRisk),
    title: asString(raw.title),
    requirementDescription: asString(raw.requirementDescription),
    required: Boolean(raw.required),
    currentAssigneeId: asString(raw.currentAssigneeId),
    currentAssigneeLogin: asString(raw.currentAssigneeLogin),
    currentAssigneeName: asString(raw.currentAssigneeName),
    status: asTaskStatus(raw.status),
    acceptanceCriteria: asString(raw.acceptanceCriteria),
    sourceDraftItemId: asString(raw.sourceDraftItemId),
    dispatchConfirmationId: asString(raw.dispatchConfirmationId),
    dispatchedAt: asString(raw.dispatchedAt),
    version: asNumber(raw.version, 1),
    assignmentVersion: asNumber(raw.assignmentVersion, 1),
    cancelConfirmationId: asNullableString(raw.cancelConfirmationId),
    replacesTaskId: asNullableString(raw.replacesTaskId),
  }
}

export function parseMobileTaskListResponse(raw: unknown): MobileTaskListResponse {
  if (!isRecord(raw) || !Array.isArray(raw.items)) {
    throw new Error('协同任务列表响应不符合契约')
  }
  return {
    page: asNumber(raw.page, 1),
    size: asNumber(raw.size, 20),
    total: asNumber(raw.total, raw.items.length),
    items: raw.items.map(parseTaskSummary),
  }
}

export function parseMobileTaskDetailResponse(raw: unknown): MobileTaskDetail {
  if (!isRecord(raw) || typeof raw.taskId !== 'string' || !isRecord(raw.incidentSummary)) {
    throw new Error('协同任务详情响应不符合契约')
  }
  const inc = raw.incidentSummary
  const attachments = parseAttachments(raw.attachments)
  const basisCitations = Array.isArray(raw.basisCitations)
    ? raw.basisCitations
        .filter(isRecord)
        .map(c => ({
          clauseVersionId: asString(c.clauseVersionId),
          clauseId: asString(c.clauseId),
          recordedMaterialRevision: asNumber(c.recordedMaterialRevision, 1),
          isCritical: Boolean(c.isCritical),
          supportedStatement: asString(c.supportedStatement),
          locator: asString(c.locator),
          edition: asString(c.edition),
          sourceTitle: asString(c.sourceTitle),
        }))
    : []
  const feedbacks = Array.isArray(raw.feedbacks)
    ? raw.feedbacks.map(parseTaskFeedback)
    : []

  return {
    taskId: raw.taskId,
    incidentId: asString(raw.incidentId),
    requirementId: asString(raw.requirementId),
    campusId: asString(raw.campusId),
    campusCode: asString(raw.campusCode),
    campusName: asString(raw.campusName),
    title: asString(raw.title),
    requirementDescription: asString(raw.requirementDescription),
    required: Boolean(raw.required),
    currentAssigneeId: asString(raw.currentAssigneeId),
    currentAssigneeLogin: asString(raw.currentAssigneeLogin),
    currentAssigneeName: asString(raw.currentAssigneeName),
    status: asTaskStatus(raw.status),
    acceptanceCriteria: asString(raw.acceptanceCriteria),
    sourceDraftItemId: asString(raw.sourceDraftItemId),
    dispatchConfirmationId: asString(raw.dispatchConfirmationId),
    dispatchedBy: asString(raw.dispatchedBy),
    dispatchedByName: asString(raw.dispatchedByName),
    dispatchedAt: asString(raw.dispatchedAt),
    version: asNumber(raw.version, 1),
    assignmentVersion: asNumber(raw.assignmentVersion, 1),
    cancelConfirmationId: asNullableString(raw.cancelConfirmationId),
    replacesTaskId: asNullableString(raw.replacesTaskId),
    requirementWaived: Boolean(raw.requirementWaived),
    requirementWaivedAt: asNullableString(raw.requirementWaivedAt),
    requirementWaiverReason: asNullableString(raw.requirementWaiverReason),
    incidentSummary: {
      incidentId: asString(inc.incidentId),
      campusId: asString(inc.campusId),
      campusCode: asString(inc.campusCode),
      campusName: asString(inc.campusName),
      locationSummary: asNullableString(inc.locationSummary),
      phase: asString(inc.phase),
      currentRisk: asNullableString(inc.currentRisk),
      primaryWarningTitle: asNullableString(inc.primaryWarningTitle),
      acceptedAt: asNullableString(inc.acceptedAt),
    },
    attachments,
    basisCitations,
    feedbacks,
  }
}

export function parseSubmitTaskFeedbackResponse(raw: unknown): SubmitMobileTaskFeedbackResponse {
  if (!isRecord(raw) || !isRecord(raw.feedback) || !isRecord(raw.task)) {
    throw new Error('任务反馈提交响应不符合契约')
  }
  return {
    replayed: Boolean(raw.replayed),
    feedback: parseTaskFeedback(raw.feedback),
    task: parseMobileTaskDetailResponse(raw.task),
  }
}

export function canResponderSubmitFeedback(task: MobileTaskDetail): boolean {
  if (task.incidentSummary.phase === 'CLOSED') {
    return false
  }
  return task.status === 'ASSIGNED' || task.status === 'IN_PROGRESS'
}

export function findLatestRejectionReason(task: MobileTaskDetail): string | null {
  for (let i = task.feedbacks.length - 1; i >= 0; i--) {
    const fb = task.feedbacks[i]
    if (fb && fb.review?.result === 'REJECT') {
      return fb.review.reason || '管理员已退回补充，请按验收标准补充说明后重新提交最终结果'
    }
  }
  return null
}

export function validateTaskFeedbackForm(input: SubmitMobileTaskFeedbackInput): string | null {
  if (input.kind !== 'PROGRESS' && input.kind !== 'FINAL_RESULT') {
    return '请选择反馈类型（阶段进度或最终结果）'
  }
  const trimmed = input.content.trim()
  if (trimmed.length === 0) {
    return '请填写现场处置进展或完成结果说明'
  }
  if (trimmed.length > 4000) {
    return '反馈内容不能超过 4000 字符'
  }
  if (!Number.isInteger(input.expectedTaskVersion) || input.expectedTaskVersion < 1) {
    return '缺少有效的任务版本号，请先刷新任务详情'
  }
  if (input.attachmentIds.length > 10) {
    return '单次反馈最多上传 10 个现场附件'
  }
  return null
}

export function buildSubmitTaskFeedbackPayload(
  input: SubmitMobileTaskFeedbackInput,
): Record<string, unknown> {
  return {
    kind: input.kind,
    content: input.content.trim(),
    expectedTaskVersion: input.expectedTaskVersion,
    attachmentIds: [...input.attachmentIds],
  }
}

export function deriveFeedbackKindLabel(kind: MobileTaskFeedbackKind): string {
  return kind === 'FINAL_RESULT' ? '最终结果（提交验收）' : '阶段进度反馈'
}

export function deriveReviewResultBadge(result: MobileTaskReviewResult): TaskStatusBadge {
  return result === 'ACCEPT'
    ? { label: '管理员验收通过', tagType: 'success' }
    : { label: '退回补充', tagType: 'warning' }
}

export function deriveTaskStatusBadge(status: MobileTaskStatus): TaskStatusBadge {
  switch (status) {
    case 'ASSIGNED':
      return { label: '已派发待响应', tagType: 'primary' }
    case 'IN_PROGRESS':
      return { label: '现场执行中', tagType: 'warning' }
    case 'SUBMITTED':
      return { label: '已提交待验收', tagType: 'primary' }
    case 'ACCEPTED':
      return { label: '验收通过', tagType: 'success' }
    case 'CANCELLED':
      return { label: '已撤销', tagType: 'danger' }
  }
}

export function buildTasksQueryPath(params?: {
  status?: MobileTaskStatus | 'ALL'
  page?: number
  size?: number
}): string {
  const queryParts: string[] = []
  if (params?.status && params.status !== 'ALL') {
    queryParts.push(`status=${encodeURIComponent(params.status)}`)
  }
  if (params?.page && params.page >= 1) {
    queryParts.push(`page=${params.page}`)
  }
  if (params?.size && params.size >= 1) {
    queryParts.push(`size=${params.size}`)
  }
  return queryParts.length > 0 ? `/api/v1/tasks?${queryParts.join('&')}` : '/api/v1/tasks'
}

export function buildTaskDetailUrl(taskId: string): string {
  return `/pages/tasks/detail?taskId=${encodeURIComponent(taskId)}`
}

export function generateMobileTaskIdempotencyKey(prefix = 'm-fb'): string {
  const rand = Math.random().toString(16).slice(2, 10)
  return `${prefix}-${Date.now()}-${rand}`.slice(0, 128)
}
