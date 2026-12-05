import { describe, expect, it } from 'vitest'
import {
  resolveDeliveryKindLabel,
  applyAckReceipt,
  applyReadReceipt,
  canSubmitAcknowledgement,
  deriveReceiptBadge,
  parseInboxDetailResponse,
  parseInboxListResponse,
  parseInboxReceiptResponse,
  recalculateInboxCounters,
} from './inbox-model'

describe('delivery labels', () => {
  it('distinguishes the original, correction, and withdrawal for recipients', () => {
    expect(resolveDeliveryKindLabel('INITIAL')).toBe('首次发布')
    expect(resolveDeliveryKindLabel('CORRECTION')).toBe('更正通知')
    expect(resolveDeliveryKindLabel('RETRACTION')).toBe('撤回通知')
  })
})

const DELIVERY_ID = '99999999-9999-4999-8999-000000000001'
const NOTICE_ID = '66666666-6666-4666-8666-000000000001'
const EAST_ID = '11111111-1111-4111-8111-000000000001'

function sampleRawDetail(overrides: Record<string, unknown> = {}) {
  return {
    deliveryId: DELIVERY_ID,
    noticeId: NOTICE_ID,
    noticeKind: 'WARNING',
    deliveryKind: 'INITIAL',
    seq: 1,
    title: '东校区暴雨黄色预警',
    body: '东门地下通道易积水，请绕行北门。',
    needsAck: true,
    publishedAt: '2026-12-05T08:06:00Z',
    publishedByName: '李华（东校区值班管理员）',
    campusAtPublish: EAST_ID,
    campusName: '东校区',
    roleAtPublish: 'STUDENT_STAFF',
    readAt: null,
    acknowledgedAt: null,
    ...overrides,
  }
}

describe('mobile S02 inbox-model pure TS logic', () => {
  it('parses inbox list, detail, and receipt responses strictly according to notices.md contract', () => {
    const list = parseInboxListResponse({
      page: 1,
      size: 20,
      total: 1,
      unreadCount: 1,
      pendingAckCount: 1,
      items: [
        {
          ...sampleRawDetail(),
          bodyPreview: '东门地下通道易积水...',
        },
      ],
    })
    expect(list.unreadCount).toBe(1)
    expect(list.items[0]?.title).toBe('东校区暴雨黄色预警')
    expect(list.items[0]?.readAt).toBeNull()

    const detail = parseInboxDetailResponse(sampleRawDetail())
    expect(detail.body).toContain('东门地下通道')

    const receipt = parseInboxReceiptResponse({
      deliveryId: DELIVERY_ID,
      noticeId: NOTICE_ID,
      needsAck: true,
      readAt: '2026-12-05T08:10:00Z',
      acknowledgedAt: null,
    })
    expect(receipt.readAt).toBe('2026-12-05T08:10:00Z')
    expect(receipt.acknowledgedAt).toBeNull()
  })

  it('rejects malformed inbox payloads', () => {
    expect(() => parseInboxListResponse({ page: '1' })).toThrow()
    expect(() => parseInboxDetailResponse(sampleRawDetail({ noticeKind: 'INVALID' }))).toThrow()
    expect(() => parseInboxReceiptResponse({ deliveryId: DELIVERY_ID })).toThrow()
  })

  it('distinguishes unread, read-only, and actively acknowledged states and preserves first timestamps', () => {
    const unread = parseInboxDetailResponse(sampleRawDetail())
    expect(deriveReceiptBadge(unread).code).toBe('UNREAD')
    expect(canSubmitAcknowledgement(unread)).toBe(true)

    // Opening body applies read receipt ONLY -> acknowledgedAt stays null
    const readOnce = applyReadReceipt(unread, {
      deliveryId: DELIVERY_ID,
      noticeId: NOTICE_ID,
      needsAck: true,
      readAt: '2026-12-05T08:10:00Z',
      acknowledgedAt: null,
    })
    expect(readOnce.readAt).toBe('2026-12-05T08:10:00Z')
    expect(readOnce.acknowledgedAt).toBeNull()
    expect(deriveReceiptBadge(readOnce).code).toBe('READ_PENDING_ACK')
    expect(canSubmitAcknowledgement(readOnce)).toBe(true)

    // Repeated read preserves first readAt
    const readTwice = applyReadReceipt(readOnce, {
      deliveryId: DELIVERY_ID,
      noticeId: NOTICE_ID,
      needsAck: true,
      readAt: '2026-12-05T08:15:00Z',
      acknowledgedAt: null,
    })
    expect(readTwice.readAt).toBe('2026-12-05T08:10:00Z')

    // Explicit acknowledgement updates acknowledgedAt ONLY and preserves readAt
    const ackedOnce = applyAckReceipt(readTwice, {
      deliveryId: DELIVERY_ID,
      noticeId: NOTICE_ID,
      needsAck: true,
      readAt: '2026-12-05T08:10:00Z',
      acknowledgedAt: '2026-12-05T08:12:00Z',
    })
    expect(ackedOnce.readAt).toBe('2026-12-05T08:10:00Z')
    expect(ackedOnce.acknowledgedAt).toBe('2026-12-05T08:12:00Z')
    expect(deriveReceiptBadge(ackedOnce).code).toBe('ACKNOWLEDGED')
    expect(canSubmitAcknowledgement(ackedOnce)).toBe(false)

    // Repeated ack preserves first acknowledgedAt
    const ackedTwice = applyAckReceipt(ackedOnce, {
      deliveryId: DELIVERY_ID,
      noticeId: NOTICE_ID,
      needsAck: true,
      readAt: '2026-12-05T08:10:00Z',
      acknowledgedAt: '2026-12-05T08:20:00Z',
    })
    expect(ackedTwice.acknowledgedAt).toBe('2026-12-05T08:12:00Z')
  })

  it('disables acknowledgement button for notices where needsAck is false', () => {
    const general = parseInboxDetailResponse(sampleRawDetail({ noticeKind: 'GENERAL', needsAck: false }))
    expect(canSubmitAcknowledgement(general)).toBe(false)

    const readGeneral = applyReadReceipt(general, {
      deliveryId: DELIVERY_ID,
      noticeId: NOTICE_ID,
      needsAck: false,
      readAt: '2026-12-05T08:10:00Z',
      acknowledgedAt: null,
    })
    expect(deriveReceiptBadge(readGeneral).code).toBe('READ')
  })

  it('recalculates unread and pending acknowledgement counters accurately', () => {
    const list = parseInboxListResponse({
      page: 1,
      size: 20,
      total: 3,
      unreadCount: 1,
      pendingAckCount: 2,
      items: [
        { ...sampleRawDetail({ deliveryId: 'd1', readAt: null, acknowledgedAt: null, needsAck: true }), bodyPreview: 'a' },
        { ...sampleRawDetail({ deliveryId: 'd2', readAt: '2026-12-05T08:10:00Z', acknowledgedAt: null, needsAck: true }), bodyPreview: 'b' },
        { ...sampleRawDetail({ deliveryId: 'd3', readAt: '2026-12-05T08:10:00Z', acknowledgedAt: '2026-12-05T08:11:00Z', needsAck: true }), bodyPreview: 'c' },
      ],
    })
    expect(recalculateInboxCounters(list.items)).toEqual({
      unreadCount: 1,
      pendingAckCount: 2,
    })
  })
})
