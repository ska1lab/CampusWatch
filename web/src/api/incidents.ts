import { http } from '@/api/http'
import type { TaskSummary } from '@/api/assistant'
import type {
  IncidentClosure,
  IncidentClosureReadiness,
  IncidentRequirement,
} from '@/api/closure'
import { generateIdempotencyKey, type ActionConfirmationResponse, type ActionDraftResponse } from '@/api/notices'

export type ReportReviewStatus = 'PENDING_REVIEW' | 'NEEDS_INFO' | 'ACCEPTED' | 'DECLINED'
export type ReportReviewDecision =
  | 'REQUEST_INFO'
  | 'DECLINE'
  | 'ACCEPT_NEW_INCIDENT'
  | 'MERGE_INTO_INCIDENT'
export type IncidentPhase = 'ACCEPTED' | 'IN_PROGRESS' | 'CLOSED'
export type RiskLevel = 'LOW' | 'MEDIUM' | 'HIGH'
export type RiskFilter = 'UNSET' | RiskLevel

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

export type ReportLinkCorrectionRequest = {
  expectedReportVersion: number
  expectedCurrentIncidentId: string
  reason: string
} & (
  | {
      targetKind: 'EXISTING'
      targetIncidentId: string
      targetCampusId: null
      expectedTargetIncidentVersion: number
    }
  | {
      targetKind: 'NEW'
      targetIncidentId: null
      targetCampusId: string
      expectedTargetIncidentVersion: null
    }
)

export interface ReportLinkCorrectionResponse {
  replayed: boolean
  receiptId: string
  reportId: string
  reportVersion: number
  previousIncidentId: string
  incidentId: string
  linkId: string
  correctedAt: string
}

export interface ReportLinkHistoryResponse {
  reportId: string
  page: number
  size: number
  total: number
  items: Array<{
    linkId: string
    incidentId: string
    campusId: string
    validFrom: string
    validTo: string | null
    operatorId: string
    reason: string | null
  }>
}

export interface ReviewReportRequest {
  decision: ReportReviewDecision
  expectedVersion: number
  targetIncidentId?: string | null
  primaryWarningId?: string | null
  adoptSourceWarning?: boolean
  reason?: string
}

export interface IncidentSummary {
  incidentId: string
  campusId: string
  campusCode: string
  campusName: string
  locationSummary: string | null
  phase: IncidentPhase
  currentRisk: RiskLevel | null
  primaryWarningId: string | null
  primaryWarningTitle: string | null
  acceptedAt: string
  acceptedBy: string
  acceptedByName: string
  intakeReportId: string | null
  firstReportedAt: string | null
  reportCount: number
  riskDecisionCount: number
  version: number
}

export interface ReviewReportResponse {
  replayed: boolean
  decision: ReportReviewDecision
  report: ReportDetailResponse
  incident: IncidentSummary | null
}

export interface IncidentListResponse {
  page: number
  size: number
  total: number
  items: IncidentSummary[]
}

export interface IncidentPrimaryWarning {
  noticeId: string
  kind: 'WARNING' | 'GENERAL'
  title: string
  firstPublishedAt: string | null
}

export interface IncidentLinkedReport {
  linkId: string
  reportId: string
  reporterId: string
  reporterName: string
  location: string
  description: string
  observedAt: string | null
  submittedAt: string
  sourceDeliveryId: string | null
  sourceNoticeId: string | null
  sourceNoticeTitle: string | null
  linkedAt: string
  linkReason: string | null
  attachments: ReportAttachment[]
  supplements: ReportSupplement[]
}

export interface RiskBasisRef {
  clauseVersionId?: string | null
  clauseKey?: string | null
  locator?: string | null
  edition?: string | null
  sourceTitle?: string | null
  note?: string | null
}

export interface RiskDecisionDraftPayload {
  newRisk: RiskLevel
  facts: string
  basisRefs: RiskBasisRef[]
  reason: string
}

export interface RiskDecision {
  decisionId: string
  incidentId: string
  previousRisk: RiskLevel | null
  newRisk: RiskLevel
  facts: string
  basisRefs: RiskBasisRef[]
  reason: string
  confirmationId: string
  decidedBy: string
  decidedByName: string
  decidedAt: string
}

export interface IncidentDetailResponse {
  incidentId: string
  campusId: string
  campusCode: string
  campusName: string
  locationSummary: string | null
  phase: IncidentPhase
  currentRisk: RiskLevel | null
  primaryWarning: IncidentPrimaryWarning | null
  acceptedAt: string
  acceptedBy: string
  acceptedByName: string
  intakeReportId: string | null
  firstReportedAt: string | null
  predecessorId: string | null
  relationKind: string | null
  version: number
  linkedReports: IncidentLinkedReport[]
  riskDecisions: RiskDecision[]
  requirements?: IncidentRequirement[]
  tasks?: TaskSummary[]
  closure?: IncidentClosure | null
  closureReadiness?: IncidentClosureReadiness | null
}

export interface UpdatePrimaryWarningRequest {
  primaryWarningId: string | null
  expectedVersion: number
  reason?: string
}

export interface ExecuteRiskDecisionRequest {
  confirmationId: string
  expectedIncidentVersion: number
}

export interface ExecuteRiskDecisionResponse {
  replayed: boolean
  receiptId: string
  decision: RiskDecision
  incident: IncidentSummary
}

export interface RiskActionDraftResponse
  extends Omit<ActionDraftResponse, 'actionType' | 'currentPayload' | 'audiencePreview'> {
  actionType: 'SET_RISK_LEVEL'
  currentPayload: RiskDecisionDraftPayload
  audiencePreview: null
}

export interface RiskActionConfirmationResponse
  extends Omit<ActionConfirmationResponse, 'actionType' | 'audienceDigest' | 'reviewedSnapshot'> {
  actionType: 'SET_RISK_LEVEL'
  audienceDigest: null
  reviewedSnapshot: {
    payload: RiskDecisionDraftPayload
    incidentId: string
    incidentCampusId: string
    incidentPhase: IncidentPhase
    previousRisk: RiskLevel | null
    incidentVersion: number
  }
}

export { generateIdempotencyKey }

export async function fetchReports(params?: {
  campusId?: string
  reviewStatus?: ReportReviewStatus
  incidentId?: string
  page?: number
  size?: number
}): Promise<ReportListResponse> {
  const response = await http.get<ReportListResponse>('/api/v1/reports', { params })
  return response.data
}

export async function fetchReportDetail(reportId: string): Promise<ReportDetailResponse> {
  const response = await http.get<ReportDetailResponse>(`/api/v1/reports/${reportId}`)
  return response.data
}

export async function fetchReportLinkHistory(reportId: string, page = 1, size = 100): Promise<ReportLinkHistoryResponse> {
  const response = await http.get<ReportLinkHistoryResponse>(
    `/api/v1/reports/${reportId}/link-history`,
    { params: { page, size } },
  )
  return response.data
}

export async function correctReportLink(
  reportId: string,
  payload: ReportLinkCorrectionRequest,
  idempotencyKey: string,
): Promise<ReportLinkCorrectionResponse> {
  const response = await http.post<ReportLinkCorrectionResponse>(
    `/api/v1/reports/${reportId}/link-corrections`,
    payload,
    { headers: { 'Idempotency-Key': idempotencyKey } },
  )
  return response.data
}

export async function reviewReport(
  reportId: string,
  payload: ReviewReportRequest,
  idempotencyKey?: string,
): Promise<ReviewReportResponse> {
  const headers = idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined
  const response = await http.post<ReviewReportResponse>(
    `/api/v1/reports/${reportId}/reviews`,
    payload,
    { headers },
  )
  return response.data
}

export async function fetchIncidents(params?: {
  campusId?: string
  phase?: IncidentPhase
  riskLevel?: RiskFilter
  page?: number
  size?: number
}): Promise<IncidentListResponse> {
  const response = await http.get<IncidentListResponse>('/api/v1/incidents', { params })
  return response.data
}

export async function fetchIncidentDetail(incidentId: string): Promise<IncidentDetailResponse> {
  const response = await http.get<IncidentDetailResponse>(`/api/v1/incidents/${incidentId}`)
  return response.data
}

export async function updateIncidentPrimaryWarning(
  incidentId: string,
  payload: UpdatePrimaryWarningRequest,
): Promise<IncidentDetailResponse> {
  const response = await http.put<IncidentDetailResponse>(
    `/api/v1/incidents/${incidentId}/primary-warning`,
    payload,
  )
  return response.data
}

export async function createRiskDecisionDraft(
  incidentId: string,
  payload: RiskDecisionDraftPayload,
  editReason?: string,
  idempotencyKey?: string,
): Promise<RiskActionDraftResponse> {
  const headers = idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined
  const response = await http.post<RiskActionDraftResponse>(
    '/api/v1/action-drafts',
    {
      actionType: 'SET_RISK_LEVEL',
      targetRef: incidentId,
      payload,
      editReason,
    },
    { headers },
  )
  return response.data
}

export async function confirmRiskDecisionDraft(
  draftId: string,
  revisionNo: number,
  expectedTargetVersion: number,
  idempotencyKey?: string,
): Promise<RiskActionConfirmationResponse> {
  const headers = idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined
  const response = await http.post<RiskActionConfirmationResponse>(
    `/api/v1/action-drafts/${draftId}/confirmations`,
    {
      revisionNo,
      expectedTargetVersion,
    },
    { headers },
  )
  return response.data
}

export async function executeRiskDecision(
  incidentId: string,
  payload: ExecuteRiskDecisionRequest,
  idempotencyKey: string,
): Promise<ExecuteRiskDecisionResponse> {
  const response = await http.post<ExecuteRiskDecisionResponse>(
    `/api/v1/incidents/${incidentId}/risk-decisions`,
    payload,
    {
      headers: {
        'Idempotency-Key': idempotencyKey,
      },
    },
  )
  return response.data
}

export async function downloadAttachmentBlob(fileId: string): Promise<Blob> {
  const response = await http.get<Blob>(`/api/v1/files/${fileId}`, {
    responseType: 'blob',
  })
  return response.data
}
