export type ReportReviewStatus = 'PENDING_REVIEW' | 'NEEDS_INFO' | 'ACCEPTED' | 'DECLINED'
export type IncidentPhase = 'ACCEPTED' | 'IN_PROGRESS' | 'CLOSED'
export type RiskLevel = 'LOW' | 'MEDIUM' | 'HIGH'

export interface ReportAttachment {
  fileId: string
  originalFilename: string
  mediaType: string
  size: number
  createdAt: string
}

export interface ReportSupplement {
  supplementId: string
  authorId: string
  authorName: string
  content: string
  createdAt: string
  attachments: ReportAttachment[]
}

export interface ReportSourceDelivery {
  deliveryId: string
  noticeId: string
  noticeKind: 'WARNING' | 'GENERAL'
  seq: number
  title: string
  publishedAt: string | null
}

export interface ReportCurrentLink {
  linkId: string
  incidentId: string
  incidentCampusId: string
  incidentPhase: IncidentPhase
  currentRisk: RiskLevel | null
  linkedAt: string | null
  reason: string | null
}

export interface ReportListItem {
  reportId: string
  reporterId: string
  reporterName: string
  occurredCampusId: string
  occurredCampusCode: string
  occurredCampusName: string
  location: string
  description: string
  observedAt: string | null
  submittedAt: string
  sourceDeliveryId: string | null
  sourceNoticeId: string | null
  sourceNoticeTitle: string | null
  sourceNoticeKind: 'WARNING' | 'GENERAL' | null
  reviewStatus: ReportReviewStatus
  reviewReason: string | null
  reviewedAt: string | null
  currentIncidentId: string | null
  attachmentCount: number
  supplementCount: number
  version: number
}

export interface ReportListResponse {
  page: number
  size: number
  total: number
  items: ReportListItem[]
}

export interface ReportDetailResponse {
  reportId: string
  reporterId: string
  reporterName: string
  occurredCampusId: string
  occurredCampusCode: string
  occurredCampusName: string
  location: string
  description: string
  observedAt: string | null
  submittedAt: string
  sourceDelivery: ReportSourceDelivery | null
  reviewStatus: ReportReviewStatus
  reviewReason: string | null
  reviewedBy: string | null
  reviewedByName: string | null
  reviewedAt: string | null
  currentLink: ReportCurrentLink | null
  attachments: ReportAttachment[]
  supplements: ReportSupplement[]
  version: number
}

export interface ReportProgressIncident {
  incidentId: string
  campusId: string
  campusName: string
  phase: IncidentPhase
  currentRisk: RiskLevel | null
  riskDecided: boolean
  acceptedAt: string | null
  primaryWarningTitle: string | null
}

export interface ReportProgressResponse {
  reportId: string
  occurredCampusId: string
  occurredCampusName: string
  location: string
  submittedAt: string
  reviewStatus: ReportReviewStatus
  reviewReason: string | null
  reviewedAt: string | null
  supplementCount: number
  attachmentCount: number
  statusSummary: string
  linkedIncident: ReportProgressIncident | null
}

export interface UploadedReportFile {
  fileId: string
  originalFilename: string
  mediaType: string
  size: number
}

export interface CreateReportFormInput {
  occurredCampusId: string
  location: string
  description: string
  sourceDeliveryId?: string | null
  attachmentIds?: string[]
}

export interface CreateSupplementFormInput {
  content: string
  attachmentIds: string[]
}

export interface ReportBadgeModel {
  label: string
  tagType: 'default' | 'primary' | 'success' | 'warning' | 'danger'
}

export interface WarningEntryContext {
  sourceDeliveryId: string | null
  sourceTitle: string | null
  campusId: string | null
}

const VALID_REVIEW_STATUSES = new Set<ReportReviewStatus>([
  'PENDING_REVIEW',
  'NEEDS_INFO',
  'ACCEPTED',
  'DECLINED',
])
const VALID_PHASES = new Set<IncidentPhase>(['ACCEPTED', 'IN_PROGRESS', 'CLOSED'])
const VALID_RISKS = new Set<RiskLevel>(['LOW', 'MEDIUM', 'HIGH'])

function asRecord(raw: unknown, label: string): Record<string, unknown> {
  if (!raw || typeof raw !== 'object') {
    throw new Error(`Invalid ${label} payload`)
  }
  return raw as Record<string, unknown>
}

function asString(value: unknown, field: string): string {
  if (typeof value !== 'string') {
    throw new Error(`Expected string for ${field}`)
  }
  return value
}

function asNullableString(value: unknown): string | null {
  return typeof value === 'string' ? value : null
}

function asNumber(value: unknown, field: string): number {
  if (typeof value !== 'number' || Number.isNaN(value)) {
    throw new Error(`Expected number for ${field}`)
  }
  return value
}

export function parseReportAttachment(raw: unknown): ReportAttachment {
  const data = asRecord(raw, 'ReportAttachment')
  return {
    fileId: asString(data.fileId, 'fileId'),
    originalFilename: asString(data.originalFilename, 'originalFilename'),
    mediaType: asString(data.mediaType, 'mediaType'),
    size: asNumber(data.size, 'size'),
    createdAt: asString(data.createdAt, 'createdAt'),
  }
}

export function parseUploadedReportFile(raw: unknown): UploadedReportFile {
  const data = asRecord(raw, 'FileAssetResponse')
  return {
    fileId: asString(data.fileId, 'fileId'),
    originalFilename: asString(data.originalFilename, 'originalFilename'),
    mediaType: asString(data.mediaType, 'mediaType'),
    size: asNumber(data.size, 'size'),
  }
}

export function parseReportSupplement(raw: unknown): ReportSupplement {
  const data = asRecord(raw, 'ReportSupplement')
  const attachments = Array.isArray(data.attachments)
    ? data.attachments.map(parseReportAttachment)
    : []
  return {
    supplementId: asString(data.supplementId, 'supplementId'),
    authorId: asString(data.authorId, 'authorId'),
    authorName: asString(data.authorName, 'authorName'),
    content: typeof data.content === 'string' ? data.content : '',
    createdAt: asString(data.createdAt, 'createdAt'),
    attachments,
  }
}

export function parseReportListItem(raw: unknown): ReportListItem {
  const data = asRecord(raw, 'ReportListItem')
  const status = asString(data.reviewStatus, 'reviewStatus') as ReportReviewStatus
  if (!VALID_REVIEW_STATUSES.has(status)) {
    throw new Error(`Unsupported reviewStatus: ${status}`)
  }
  return {
    reportId: asString(data.reportId, 'reportId'),
    reporterId: asString(data.reporterId, 'reporterId'),
    reporterName: asString(data.reporterName, 'reporterName'),
    occurredCampusId: asString(data.occurredCampusId, 'occurredCampusId'),
    occurredCampusCode: asString(data.occurredCampusCode, 'occurredCampusCode'),
    occurredCampusName: asString(data.occurredCampusName, 'occurredCampusName'),
    location: asString(data.location, 'location'),
    description: asString(data.description, 'description'),
    observedAt: asNullableString(data.observedAt),
    submittedAt: asString(data.submittedAt, 'submittedAt'),
    sourceDeliveryId: asNullableString(data.sourceDeliveryId),
    sourceNoticeId: asNullableString(data.sourceNoticeId),
    sourceNoticeTitle: asNullableString(data.sourceNoticeTitle),
    sourceNoticeKind:
      data.sourceNoticeKind === 'WARNING' || data.sourceNoticeKind === 'GENERAL'
        ? data.sourceNoticeKind
        : null,
    reviewStatus: status,
    reviewReason: asNullableString(data.reviewReason),
    reviewedAt: asNullableString(data.reviewedAt),
    currentIncidentId: asNullableString(data.currentIncidentId),
    attachmentCount: asNumber(data.attachmentCount, 'attachmentCount'),
    supplementCount: asNumber(data.supplementCount, 'supplementCount'),
    version: asNumber(data.version, 'version'),
  }
}

export function parseReportListResponse(raw: unknown): ReportListResponse {
  const data = asRecord(raw, 'ReportListResponse')
  if (!Array.isArray(data.items)) {
    throw new Error('Expected items array in ReportListResponse')
  }
  return {
    page: asNumber(data.page, 'page'),
    size: asNumber(data.size, 'size'),
    total: asNumber(data.total, 'total'),
    items: data.items.map(parseReportListItem),
  }
}

export function parseReportDetailResponse(raw: unknown): ReportDetailResponse {
  const data = asRecord(raw, 'ReportDetailResponse')
  const status = asString(data.reviewStatus, 'reviewStatus') as ReportReviewStatus
  if (!VALID_REVIEW_STATUSES.has(status)) {
    throw new Error(`Unsupported reviewStatus: ${status}`)
  }

  let sourceDelivery: ReportSourceDelivery | null = null
  if (data.sourceDelivery && typeof data.sourceDelivery === 'object') {
    const sd = data.sourceDelivery as Record<string, unknown>
    sourceDelivery = {
      deliveryId: asString(sd.deliveryId, 'sourceDelivery.deliveryId'),
      noticeId: asString(sd.noticeId, 'sourceDelivery.noticeId'),
      noticeKind: sd.noticeKind === 'GENERAL' ? 'GENERAL' : 'WARNING',
      seq: asNumber(sd.seq, 'sourceDelivery.seq'),
      title: asString(sd.title, 'sourceDelivery.title'),
      publishedAt: asNullableString(sd.publishedAt),
    }
  }

  let currentLink: ReportCurrentLink | null = null
  if (data.currentLink && typeof data.currentLink === 'object') {
    const cl = data.currentLink as Record<string, unknown>
    const phase = asString(cl.incidentPhase, 'currentLink.incidentPhase') as IncidentPhase
    if (!VALID_PHASES.has(phase)) {
      throw new Error(`Unsupported incidentPhase: ${phase}`)
    }
    const risk = typeof cl.currentRisk === 'string' && VALID_RISKS.has(cl.currentRisk as RiskLevel)
      ? (cl.currentRisk as RiskLevel)
      : null
    currentLink = {
      linkId: asString(cl.linkId, 'currentLink.linkId'),
      incidentId: asString(cl.incidentId, 'currentLink.incidentId'),
      incidentCampusId: asString(cl.incidentCampusId, 'currentLink.incidentCampusId'),
      incidentPhase: phase,
      currentRisk: risk,
      linkedAt: asNullableString(cl.linkedAt),
      reason: asNullableString(cl.reason),
    }
  }

  return {
    reportId: asString(data.reportId, 'reportId'),
    reporterId: asString(data.reporterId, 'reporterId'),
    reporterName: asString(data.reporterName, 'reporterName'),
    occurredCampusId: asString(data.occurredCampusId, 'occurredCampusId'),
    occurredCampusCode: asString(data.occurredCampusCode, 'occurredCampusCode'),
    occurredCampusName: asString(data.occurredCampusName, 'occurredCampusName'),
    location: asString(data.location, 'location'),
    description: asString(data.description, 'description'),
    observedAt: asNullableString(data.observedAt),
    submittedAt: asString(data.submittedAt, 'submittedAt'),
    sourceDelivery,
    reviewStatus: status,
    reviewReason: asNullableString(data.reviewReason),
    reviewedBy: asNullableString(data.reviewedBy),
    reviewedByName: asNullableString(data.reviewedByName),
    reviewedAt: asNullableString(data.reviewedAt),
    currentLink,
    attachments: Array.isArray(data.attachments)
      ? data.attachments.map(parseReportAttachment)
      : [],
    supplements: Array.isArray(data.supplements)
      ? data.supplements.map(parseReportSupplement)
      : [],
    version: asNumber(data.version, 'version'),
  }
}

export function parseReportProgressResponse(raw: unknown): ReportProgressResponse {
  const data = asRecord(raw, 'ReportProgressResponse')
  const status = asString(data.reviewStatus, 'reviewStatus') as ReportReviewStatus
  if (!VALID_REVIEW_STATUSES.has(status)) {
    throw new Error(`Unsupported reviewStatus: ${status}`)
  }

  let linkedIncident: ReportProgressIncident | null = null
  if (data.linkedIncident && typeof data.linkedIncident === 'object') {
    const li = data.linkedIncident as Record<string, unknown>
    const phase = asString(li.phase, 'linkedIncident.phase') as IncidentPhase
    if (!VALID_PHASES.has(phase)) {
      throw new Error(`Unsupported phase: ${phase}`)
    }
    const currentRisk = typeof li.currentRisk === 'string' && VALID_RISKS.has(li.currentRisk as RiskLevel)
      ? (li.currentRisk as RiskLevel)
      : null
    linkedIncident = {
      incidentId: asString(li.incidentId, 'linkedIncident.incidentId'),
      campusId: asString(li.campusId, 'linkedIncident.campusId'),
      campusName: asString(li.campusName, 'linkedIncident.campusName'),
      phase,
      currentRisk,
      riskDecided: Boolean(li.riskDecided),
      acceptedAt: asNullableString(li.acceptedAt),
      primaryWarningTitle: asNullableString(li.primaryWarningTitle),
    }
  }

  return {
    reportId: asString(data.reportId, 'reportId'),
    occurredCampusId: asString(data.occurredCampusId, 'occurredCampusId'),
    occurredCampusName: asString(data.occurredCampusName, 'occurredCampusName'),
    location: asString(data.location, 'location'),
    submittedAt: asString(data.submittedAt, 'submittedAt'),
    reviewStatus: status,
    reviewReason: asNullableString(data.reviewReason),
    reviewedAt: asNullableString(data.reviewedAt),
    supplementCount: asNumber(data.supplementCount, 'supplementCount'),
    attachmentCount: asNumber(data.attachmentCount, 'attachmentCount'),
    statusSummary: asString(data.statusSummary, 'statusSummary'),
    linkedIncident,
  }
}

export function validateCreateReportForm(input: CreateReportFormInput): string | null {
  if (!input.occurredCampusId || !input.occurredCampusId.trim()) {
    return '请选择事件发生校区'
  }
  const location = input.location.trim()
  if (!location) {
    return '请填写可定位的具体地点（如楼栋、楼层或出入口）'
  }
  if (location.length > 200) {
    return '发生地点长度不能超过 200 字'
  }
  const description = input.description.trim()
  if (!description) {
    return '请填写现场情况描述'
  }
  if (description.length > 4000) {
    return '现场描述长度不能超过 4000 字'
  }
  return null
}

export function validateSupplementForm(input: CreateSupplementFormInput): string | null {
  const content = input.content.trim()
  if (!content && input.attachmentIds.length === 0) {
    return '请填写补充说明或至少上传一张现场照片'
  }
  if (content.length > 4000) {
    return '补充说明长度不能超过 4000 字'
  }
  return null
}

export function buildCreateReportPayload(input: CreateReportFormInput): Record<string, unknown> {
  return {
    occurredCampusId: input.occurredCampusId.trim(),
    location: input.location.trim(),
    description: input.description.trim(),
    sourceDeliveryId: input.sourceDeliveryId?.trim() || null,
    attachmentIds: input.attachmentIds ?? [],
  }
}

export function buildReportEntryUrl(context: Partial<WarningEntryContext>): string {
  const params: string[] = []
  if (context.sourceDeliveryId?.trim()) {
    params.push(`sourceDeliveryId=${encodeURIComponent(context.sourceDeliveryId.trim())}`)
  }
  if (context.sourceTitle?.trim()) {
    params.push(`sourceTitle=${encodeURIComponent(context.sourceTitle.trim())}`)
  }
  if (context.campusId?.trim()) {
    params.push(`campusId=${encodeURIComponent(context.campusId.trim())}`)
  }
  return params.length > 0 ? `/pages/report/index?${params.join('&')}` : '/pages/report/index'
}

export function parseWarningEntryQuery(query?: Record<string, unknown>): WarningEntryContext {
  const decode = (v: unknown): string | null => {
    if (typeof v !== 'string' || !v.trim()) {
      return null
    }
    try {
      return decodeURIComponent(v).trim()
    }
    catch {
      return v.trim()
    }
  }
  return {
    sourceDeliveryId: decode(query?.sourceDeliveryId),
    sourceTitle: decode(query?.sourceTitle),
    campusId: decode(query?.campusId),
  }
}

export function deriveReviewStatusBadge(status: ReportReviewStatus): ReportBadgeModel {
  switch (status) {
    case 'ACCEPTED':
      return { label: '已受理', tagType: 'success' }
    case 'NEEDS_INFO':
      return { label: '待补充', tagType: 'warning' }
    case 'DECLINED':
      return { label: '不予受理', tagType: 'danger' }
    default:
      return { label: '待审核', tagType: 'primary' }
  }
}

export function deriveRiskBadge(risk: RiskLevel | null): ReportBadgeModel {
  switch (risk) {
    case 'HIGH':
      return { label: '高风险', tagType: 'danger' }
    case 'MEDIUM':
      return { label: '中风险', tagType: 'warning' }
    case 'LOW':
      return { label: '低风险', tagType: 'primary' }
    default:
      return { label: '待定级', tagType: 'default' }
  }
}

export function resolvePhaseLabel(phase: IncidentPhase): string {
  switch (phase) {
    case 'ACCEPTED':
      return '已受理'
    case 'IN_PROGRESS':
      return '处置中'
    case 'CLOSED':
      return '已结案'
  }
}

export function canAddSupplement(status: ReportReviewStatus): boolean {
  return status !== 'DECLINED'
}

export function generateMobileIdempotencyKey(prefix: string, nowMs = Date.now()): string {
  const rand = Math.random().toString(36).slice(2, 10)
  return `${prefix}-${nowMs}-${rand}`
}
