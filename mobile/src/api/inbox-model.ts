import type { ActorRole } from './auth-model'

export type NoticeKind = 'WARNING' | 'GENERAL'
export type DeliveryKind = 'INITIAL' | 'CORRECTION' | 'RETRACTION'
export type InboxStatusFilter = 'ALL' | 'UNREAD' | 'NEEDS_ACK' | 'ACKNOWLEDGED'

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

export interface ReceiptBadgeModel {
  code: 'UNREAD' | 'READ_PENDING_ACK' | 'ACKNOWLEDGED' | 'READ'
  label: string
  tagType: 'danger' | 'warning' | 'success' | 'primary'
}

const VALID_NOTICE_KINDS = new Set<NoticeKind>(['WARNING', 'GENERAL'])
const VALID_DELIVERY_KINDS = new Set<DeliveryKind>(['INITIAL', 'CORRECTION', 'RETRACTION'])
const VALID_ROLES = new Set<ActorRole>(['STUDENT_STAFF', 'DUTY_ADMIN', 'RESPONDER'])

function parseNullableString(raw: unknown, fieldName: string): string | null {
  if (raw === null || raw === undefined) {
    return null
  }
  if (typeof raw !== 'string') {
    throw new TypeError(`Field "${fieldName}" must be a string or null`)
  }
  return raw
}

export function parseInboxListItem(raw: unknown): InboxListItem {
  if (!raw || typeof raw !== 'object') {
    throw new Error('Invalid InboxListItem payload')
  }
  const data = raw as Record<string, unknown>
  if (
    typeof data.deliveryId !== 'string'
    || typeof data.noticeId !== 'string'
    || typeof data.noticeKind !== 'string'
    || !VALID_NOTICE_KINDS.has(data.noticeKind as NoticeKind)
    || typeof data.deliveryKind !== 'string'
    || !VALID_DELIVERY_KINDS.has(data.deliveryKind as DeliveryKind)
    || typeof data.seq !== 'number'
    || typeof data.title !== 'string'
    || typeof data.bodyPreview !== 'string'
    || typeof data.needsAck !== 'boolean'
    || typeof data.publishedAt !== 'string'
    || typeof data.publishedByName !== 'string'
    || typeof data.campusAtPublish !== 'string'
    || typeof data.campusName !== 'string'
    || typeof data.roleAtPublish !== 'string'
    || !VALID_ROLES.has(data.roleAtPublish as ActorRole)
  ) {
    throw new Error('InboxListItem does not match /api/v1/inbox contract')
  }
  return {
    deliveryId: data.deliveryId,
    noticeId: data.noticeId,
    noticeKind: data.noticeKind as NoticeKind,
    deliveryKind: data.deliveryKind as DeliveryKind,
    seq: data.seq,
    title: data.title,
    bodyPreview: data.bodyPreview,
    needsAck: data.needsAck,
    publishedAt: data.publishedAt,
    publishedByName: data.publishedByName,
    campusAtPublish: data.campusAtPublish,
    campusName: data.campusName,
    roleAtPublish: data.roleAtPublish as ActorRole,
    readAt: parseNullableString(data.readAt, 'readAt'),
    acknowledgedAt: parseNullableString(data.acknowledgedAt, 'acknowledgedAt'),
  }
}

export function parseInboxListResponse(raw: unknown): InboxListResponse {
  if (!raw || typeof raw !== 'object') {
    throw new Error('Invalid InboxListResponse payload')
  }
  const data = raw as Record<string, unknown>
  if (
    typeof data.page !== 'number'
    || typeof data.size !== 'number'
    || typeof data.total !== 'number'
    || typeof data.unreadCount !== 'number'
    || typeof data.pendingAckCount !== 'number'
    || !Array.isArray(data.items)
  ) {
    throw new Error('InboxListResponse does not match /api/v1/inbox contract')
  }
  return {
    page: data.page,
    size: data.size,
    total: data.total,
    unreadCount: data.unreadCount,
    pendingAckCount: data.pendingAckCount,
    items: data.items.map(parseInboxListItem),
  }
}

export function parseInboxDetailResponse(raw: unknown): InboxDetailResponse {
  if (!raw || typeof raw !== 'object') {
    throw new Error('Invalid InboxDetailResponse payload')
  }
  const data = raw as Record<string, unknown>
  if (
    typeof data.deliveryId !== 'string'
    || typeof data.noticeId !== 'string'
    || typeof data.noticeKind !== 'string'
    || !VALID_NOTICE_KINDS.has(data.noticeKind as NoticeKind)
    || typeof data.deliveryKind !== 'string'
    || !VALID_DELIVERY_KINDS.has(data.deliveryKind as DeliveryKind)
    || typeof data.seq !== 'number'
    || typeof data.title !== 'string'
    || typeof data.body !== 'string'
    || typeof data.needsAck !== 'boolean'
    || typeof data.publishedAt !== 'string'
    || typeof data.publishedByName !== 'string'
    || typeof data.campusAtPublish !== 'string'
    || typeof data.campusName !== 'string'
    || typeof data.roleAtPublish !== 'string'
    || !VALID_ROLES.has(data.roleAtPublish as ActorRole)
  ) {
    throw new Error('InboxDetailResponse does not match /api/v1/inbox/{deliveryId} contract')
  }
  return {
    deliveryId: data.deliveryId,
    noticeId: data.noticeId,
    noticeKind: data.noticeKind as NoticeKind,
    deliveryKind: data.deliveryKind as DeliveryKind,
    seq: data.seq,
    title: data.title,
    body: data.body,
    needsAck: data.needsAck,
    publishedAt: data.publishedAt,
    publishedByName: data.publishedByName,
    campusAtPublish: data.campusAtPublish,
    campusName: data.campusName,
    roleAtPublish: data.roleAtPublish as ActorRole,
    readAt: parseNullableString(data.readAt, 'readAt'),
    acknowledgedAt: parseNullableString(data.acknowledgedAt, 'acknowledgedAt'),
  }
}

export function parseInboxReceiptResponse(raw: unknown): InboxReceiptResponse {
  if (!raw || typeof raw !== 'object') {
    throw new Error('Invalid InboxReceiptResponse payload')
  }
  const data = raw as Record<string, unknown>
  if (
    typeof data.deliveryId !== 'string'
    || typeof data.noticeId !== 'string'
    || typeof data.needsAck !== 'boolean'
  ) {
    throw new Error('InboxReceiptResponse does not match /api/v1/inbox receipt contract')
  }
  return {
    deliveryId: data.deliveryId,
    noticeId: data.noticeId,
    needsAck: data.needsAck,
    readAt: parseNullableString(data.readAt, 'readAt'),
    acknowledgedAt: parseNullableString(data.acknowledgedAt, 'acknowledgedAt'),
  }
}

/**
 * Derives the display receipt status distinguishing unread, read-only, and actively acknowledged.
 */
export function deriveReceiptBadge(item: {
  needsAck: boolean
  readAt: string | null
  acknowledgedAt: string | null
}): ReceiptBadgeModel {
  if (item.acknowledgedAt) {
    return { code: 'ACKNOWLEDGED', label: '已确认收悉', tagType: 'success' }
  }
  if (!item.readAt) {
    return {
      code: 'UNREAD',
      label: item.needsAck ? '未读 · 待确认' : '未读',
      tagType: 'danger',
    }
  }
  if (item.needsAck) {
    return { code: 'READ_PENDING_ACK', label: '已读 · 待确认收悉', tagType: 'warning' }
  }
  return { code: 'READ', label: '已读', tagType: 'primary' }
}

/**
 * Applies a read receipt while strictly preserving any existing first readAt and leaving acknowledgedAt untouched.
 */
export function applyReadReceipt<T extends { readAt: string | null; acknowledgedAt: string | null }>(
  item: T,
  receipt: InboxReceiptResponse,
): T {
  return {
    ...item,
    readAt: item.readAt ?? receipt.readAt,
  }
}

/**
 * Applies an acknowledgement receipt while strictly preserving first acknowledgedAt and leaving readAt untouched.
 */
export function applyAckReceipt<T extends { readAt: string | null; acknowledgedAt: string | null }>(
  item: T,
  receipt: InboxReceiptResponse,
): T {
  return {
    ...item,
    acknowledgedAt: item.acknowledgedAt ?? receipt.acknowledgedAt,
  }
}

export function canSubmitAcknowledgement(
  detail: { needsAck: boolean; acknowledgedAt: string | null } | null,
): boolean {
  return Boolean(detail && detail.needsAck && !detail.acknowledgedAt)
}

export function recalculateInboxCounters(items: ReadonlyArray<InboxListItem>): {
  unreadCount: number
  pendingAckCount: number
} {
  let unreadCount = 0
  let pendingAckCount = 0
  for (const item of items) {
    if (!item.readAt) {
      unreadCount++
    }
    if (item.needsAck && !item.acknowledgedAt) {
      pendingAckCount++
    }
  }
  return { unreadCount, pendingAckCount }
}

export function resolveNoticeKindLabel(kind: NoticeKind): string {
  return kind === 'WARNING' ? '应急预警' : '校园通知'
}

export function resolveDeliveryKindLabel(kind: DeliveryKind): string {
  switch (kind) {
    case 'INITIAL': return '首次发布'
    case 'CORRECTION': return '更正通知'
    case 'RETRACTION': return '撤回通知'
  }
}
