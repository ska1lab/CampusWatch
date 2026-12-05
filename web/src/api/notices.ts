import { http } from '@/api/http'
import type { ActorRole } from '@/api/auth'

export type NoticeKind = 'WARNING' | 'GENERAL'
export type DeliveryKind = 'INITIAL' | 'CORRECTION' | 'RETRACTION'
export type DraftStatus = 'DRAFT' | 'CONFIRMED' | 'EXECUTED' | 'DISMISSED'
export type ConfirmationStatus = 'PENDING' | 'EXECUTED' | 'STALE'
export type RecipientReceiptFilter = 'ALL' | 'UNREAD' | 'READ_UNACKED' | 'ACKNOWLEDGED'
export type InboxStatusFilter = 'ALL' | 'UNREAD' | 'NEEDS_ACK' | 'ACKNOWLEDGED'

export interface NoticeDraftPayload {
  noticeKind: NoticeKind
  deliveryKind: DeliveryKind
  title: string
  body: string
  campusIds: string[]
  targetRoles: ActorRole[]
  needsAck: boolean
}

export interface AudienceCampusSnapshot {
  id: string
  code: string
  name: string
  directoryVersion: number
}

export interface AudienceRecipientPreview {
  accountId: string
  login: string
  displayName: string
  role: ActorRole
  campusId: string
  campusCode: string
  campusName: string
}

export interface AudiencePreview {
  totalCount: number
  audienceDigest: string
  campuses: AudienceCampusSnapshot[]
  targetRoles: ActorRole[]
  recipients: AudienceRecipientPreview[]
}

export interface DraftRevision {
  revisionNo: number
  editorId: string
  editReason: string | null
  createdAt: string
  payload: NoticeDraftPayload
}

export interface CommandReceiptSummary {
  receiptId: string
  operation: string
  idempotencyKey: string
  confirmationId: string | null
  resultRef: string
  executedAt: string
  responseSummary: Record<string, unknown>
}

export interface ReviewedNoticeSnapshot {
  payload: NoticeDraftPayload
  audience: AudiencePreview
}

export interface ActionConfirmationResponse {
  confirmationId: string
  actorId: string
  actionType: 'PUBLISH_NOTICE'
  targetRef: string
  expectedTargetVersion: number
  draftId: string
  revisionNo: number
  reviewedDigest: string
  audienceDigest: string
  confirmedAt: string
  status: ConfirmationStatus
  staleReasons: string[]
  reviewedSnapshot: ReviewedNoticeSnapshot
  receipt: CommandReceiptSummary | null
}

export interface ActionDraftResponse {
  draftId: string
  origin: 'MANUAL' | 'ASSISTANT'
  actionType: 'PUBLISH_NOTICE'
  targetRef: string
  status: DraftStatus
  currentRevisionNo: number
  authorId: string
  createdAt: string
  updatedAt: string
  currentPayload: NoticeDraftPayload
  revisions: DraftRevision[]
  audiencePreview: AudiencePreview
  latestConfirmation: ActionConfirmationResponse | null
}

export interface CreateActionDraftRequest {
  actionType: 'PUBLISH_NOTICE'
  targetRef?: string
  payload: NoticeDraftPayload
  editReason?: string
}

export interface CreateDraftRevisionRequest {
  expectedRevisionNo: number
  editReason?: string
  payload: NoticeDraftPayload
}

export interface ConfirmActionDraftRequest {
  revisionNo: number
  expectedTargetVersion: number
  reviewedAudienceDigest?: string
}

export interface PublishNoticeDeliveryRequest {
  deliveryKind: DeliveryKind
  confirmationId: string
  expectedNoticeVersion: number
}

export interface NoticeHeader {
  noticeId: string
  kind: NoticeKind
  title: string
  issuedBy: string
  issuedByName: string
  firstPublishedAt: string
  version: number
}

export interface NoticeDelivery {
  deliveryId: string
  noticeId: string
  seq: number
  kind: DeliveryKind
  parentDeliveryId: string | null
  title: string
  body: string
  needsAck: boolean
  confirmationId: string
  publishedBy: string
  publishedByName: string
  publishedAt: string
  campusIds: string[]
  targetRoles: ActorRole[]
  totalRecipients: number
  readCount: number
  acknowledgedCount: number
}

export interface PublishNoticeDeliveryResponse {
  replayed: boolean
  receiptId: string
  notice: NoticeHeader
  delivery: NoticeDelivery
}

export interface NoticeListItem {
  noticeId: string
  kind: NoticeKind
  title: string
  issuedBy: string
  issuedByName: string
  firstPublishedAt: string
  version: number
  latestDeliveryId: string
  latestSeq: number
  latestDeliveryKind: DeliveryKind
  needsAck: boolean
  campusIds: string[]
  targetRoles: ActorRole[]
  totalRecipients: number
  readCount: number
  acknowledgedCount: number
}

export interface NoticeListResponse {
  page: number
  size: number
  total: number
  items: NoticeListItem[]
}

export interface NoticeDeliveriesResponse {
  notice: NoticeHeader
  items: NoticeDelivery[]
}

export interface RecipientReceipt {
  accountId: string
  login: string
  displayName: string
  campusAtPublish: string
  campusCode: string
  campusName: string
  roleAtPublish: ActorRole
  readAt: string | null
  acknowledgedAt: string | null
}

export interface DeliveryRecipientsResponse {
  noticeId: string
  deliveryId: string
  seq: number
  needsAck: boolean
  totalRecipients: number
  readCount: number
  acknowledgedCount: number
  page: number
  size: number
  total: number
  items: RecipientReceipt[]
}

export interface InboxListItem {
  deliveryId: string
  noticeId: string
  noticeKind: NoticeKind
  deliveryKind: DeliveryKind
  seq: number
  title: string
  bodyPreview: string
  needsAck: boolean
  publishedAt: string
  publishedByName: string
  campusAtPublish: string
  campusName: string
  roleAtPublish: ActorRole
  readAt: string | null
  acknowledgedAt: string | null
}

export interface InboxListResponse {
  page: number
  size: number
  total: number
  unreadCount: number
  pendingAckCount: number
  items: InboxListItem[]
}

export interface InboxDetailResponse {
  deliveryId: string
  noticeId: string
  noticeKind: NoticeKind
  deliveryKind: DeliveryKind
  seq: number
  title: string
  body: string
  needsAck: boolean
  publishedAt: string
  publishedByName: string
  campusAtPublish: string
  campusName: string
  roleAtPublish: ActorRole
  readAt: string | null
  acknowledgedAt: string | null
}

export interface InboxReceiptResponse {
  deliveryId: string
  noticeId: string
  needsAck: boolean
  readAt: string | null
  acknowledgedAt: string | null
}

export function generateIdempotencyKey(prefix: string): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return `${prefix}-${crypto.randomUUID()}`
  }
  return `${prefix}-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
}

export async function createActionDraft(
  payload: CreateActionDraftRequest,
  idempotencyKey?: string,
): Promise<ActionDraftResponse> {
  const headers = idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined
  const response = await http.post<ActionDraftResponse>('/api/v1/action-drafts', payload, {
    headers,
  })
  return response.data
}

export async function getActionDraft(draftId: string): Promise<ActionDraftResponse> {
  const response = await http.get<ActionDraftResponse>(`/api/v1/action-drafts/${draftId}`)
  return response.data
}

export async function addDraftRevision(
  draftId: string,
  payload: CreateDraftRevisionRequest,
): Promise<ActionDraftResponse> {
  const response = await http.post<ActionDraftResponse>(
    `/api/v1/action-drafts/${draftId}/revisions`,
    payload,
  )
  return response.data
}

export async function confirmActionDraft(
  draftId: string,
  payload: ConfirmActionDraftRequest,
  idempotencyKey?: string,
): Promise<ActionConfirmationResponse> {
  const headers = idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : undefined
  const response = await http.post<ActionConfirmationResponse>(
    `/api/v1/action-drafts/${draftId}/confirmations`,
    payload,
    { headers },
  )
  return response.data
}

export async function getConfirmation(confirmationId: string): Promise<ActionConfirmationResponse> {
  const response = await http.get<ActionConfirmationResponse>(
    `/api/v1/confirmations/${confirmationId}`,
  )
  return response.data
}

export async function publishNoticeDelivery(
  noticeId: string,
  payload: PublishNoticeDeliveryRequest,
  idempotencyKey: string,
): Promise<PublishNoticeDeliveryResponse> {
  const response = await http.post<PublishNoticeDeliveryResponse>(
    `/api/v1/notices/${noticeId}/deliveries`,
    payload,
    {
      headers: {
        'Idempotency-Key': idempotencyKey,
      },
    },
  )
  return response.data
}

export async function fetchNotices(params?: {
  campusId?: string
  kind?: NoticeKind
  page?: number
  size?: number
}): Promise<NoticeListResponse> {
  const response = await http.get<NoticeListResponse>('/api/v1/notices', { params })
  return response.data
}

export async function fetchNoticeDeliveries(noticeId: string): Promise<NoticeDeliveriesResponse> {
  const response = await http.get<NoticeDeliveriesResponse>(
    `/api/v1/notices/${noticeId}/deliveries`,
  )
  return response.data
}

export async function fetchDeliveryRecipients(
  noticeId: string,
  deliveryId: string,
  params?: {
    campusId?: string
    status?: RecipientReceiptFilter
    page?: number
    size?: number
  },
): Promise<DeliveryRecipientsResponse> {
  const response = await http.get<DeliveryRecipientsResponse>(
    `/api/v1/notices/${noticeId}/deliveries/${deliveryId}/recipients`,
    { params },
  )
  return response.data
}

export async function fetchInbox(params?: {
  status?: InboxStatusFilter
  page?: number
  size?: number
}): Promise<InboxListResponse> {
  const response = await http.get<InboxListResponse>('/api/v1/inbox', { params })
  return response.data
}

export async function fetchInboxDetail(deliveryId: string): Promise<InboxDetailResponse> {
  const response = await http.get<InboxDetailResponse>(`/api/v1/inbox/${deliveryId}`)
  return response.data
}

export async function markInboxRead(deliveryId: string): Promise<InboxReceiptResponse> {
  const response = await http.put<InboxReceiptResponse>(`/api/v1/inbox/${deliveryId}/read`)
  return response.data
}

export async function acknowledgeInboxDelivery(deliveryId: string): Promise<InboxReceiptResponse> {
  const response = await http.put<InboxReceiptResponse>(
    `/api/v1/inbox/${deliveryId}/acknowledgement`,
  )
  return response.data
}
