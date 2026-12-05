export type MobileTaskStatus = 'ASSIGNED' | 'IN_PROGRESS' | 'SUBMITTED' | 'ACCEPTED' | 'CANCELLED'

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
  basisCitations: MobileTaskBasisCitation[]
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
  const attachments = Array.isArray(raw.attachments)
    ? raw.attachments
        .filter(isRecord)
        .map(a => ({
          fileId: asString(a.fileId),
          originalFilename: asString(a.originalFilename),
          mediaType: asString(a.mediaType),
          size: asNumber(a.size, 0),
          createdAt: asString(a.createdAt),
        }))
    : []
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
  }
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
