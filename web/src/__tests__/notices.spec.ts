import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { http, resetHttpAuth } from '@/api/http'
import {
  acknowledgeInboxDelivery,
  confirmActionDraft,
  createActionDraft,
  fetchDeliveryRecipients,
  fetchNotices,
  markInboxRead,
  publishNoticeDelivery,
  type ActionConfirmationResponse,
  type ActionDraftResponse,
  type DeliveryRecipientsResponse,
  type NoticeDeliveriesResponse,
  type NoticeListResponse,
  type PublishNoticeDeliveryResponse,
} from '@/api/notices'
import { useAuthStore } from '@/stores/auth'
import NoticesView from '@/views/NoticesView.vue'

const EAST_ID = '11111111-1111-4111-8111-000000000001'
const ADMIN_ID = '22222222-2222-4222-8222-000000000002'
const DRAFT_ID = '55555555-5555-4555-8555-000000000001'
const NOTICE_ID = '66666666-6666-4666-8666-000000000001'
const CONF_ID = '77777777-7777-4777-8777-000000000001'
const RECEIPT_ID = '88888888-8888-4888-8888-000000000001'
const DELIVERY_ID = '99999999-9999-4999-8999-000000000001'

function sampleDraft(): ActionDraftResponse {
  return {
    draftId: DRAFT_ID,
    origin: 'MANUAL',
    actionType: 'PUBLISH_NOTICE',
    targetRef: NOTICE_ID,
    status: 'DRAFT',
    currentRevisionNo: 1,
    authorId: ADMIN_ID,
    createdAt: '2026-12-05T08:00:00Z',
    updatedAt: '2026-12-05T08:00:00Z',
    currentPayload: {
      noticeKind: 'WARNING',
      deliveryKind: 'INITIAL',
      title: '东校区暴雨黄色预警',
      body: '请远离低洼积水路段。',
      campusIds: [EAST_ID],
      targetRoles: ['RESPONDER', 'STUDENT_STAFF'],
      needsAck: true,
    },
    revisions: [
      {
        revisionNo: 1,
        editorId: ADMIN_ID,
        editReason: '值班管理员手工拟稿',
        createdAt: '2026-12-05T08:00:00Z',
        payload: {
          noticeKind: 'WARNING',
          deliveryKind: 'INITIAL',
          title: '东校区暴雨黄色预警',
          body: '请远离低洼积水路段。',
          campusIds: [EAST_ID],
          targetRoles: ['RESPONDER', 'STUDENT_STAFF'],
          needsAck: true,
        },
      },
    ],
    audiencePreview: {
      totalCount: 2,
      audienceDigest: 'aud-digest-1',
      campuses: [{ id: EAST_ID, code: 'EAST', name: '东校区', directoryVersion: 1 }],
      targetRoles: ['RESPONDER', 'STUDENT_STAFF'],
      recipients: [
        {
          accountId: '22222222-2222-4222-8222-000000000004',
          login: 'student.east1',
          displayName: '陈晨（东校区学生）',
          role: 'STUDENT_STAFF',
          campusId: EAST_ID,
          campusCode: 'EAST',
          campusName: '东校区',
        },
        {
          accountId: '22222222-2222-4222-8222-000000000007',
          login: 'responder.east1',
          displayName: '赵强（东校区处置员）',
          role: 'RESPONDER',
          campusId: EAST_ID,
          campusCode: 'EAST',
          campusName: '东校区',
        },
      ],
    },
    latestConfirmation: null,
  }
}

function sampleConfirmation(status: 'PENDING' | 'EXECUTED' = 'PENDING'): ActionConfirmationResponse {
  const draft = sampleDraft()
  return {
    confirmationId: CONF_ID,
    actorId: ADMIN_ID,
    actionType: 'PUBLISH_NOTICE',
    targetRef: NOTICE_ID,
    expectedTargetVersion: 0,
    draftId: DRAFT_ID,
    revisionNo: 1,
    reviewedDigest: 'rev-digest-1',
    audienceDigest: 'aud-digest-1',
    confirmedAt: '2026-12-05T08:05:00Z',
    status,
    staleReasons: [],
    reviewedSnapshot: {
      payload: draft.currentPayload,
      audience: draft.audiencePreview,
    },
    receipt:
      status === 'EXECUTED'
        ? {
            receiptId: RECEIPT_ID,
            operation: 'PUBLISH_NOTICE_DELIVERY',
            idempotencyKey: 'pub-key-1',
            confirmationId: CONF_ID,
            resultRef: DELIVERY_ID,
            executedAt: '2026-12-05T08:06:00Z',
            responseSummary: { noticeId: NOTICE_ID, deliveryId: DELIVERY_ID },
          }
        : null,
  }
}

describe('Web S02 notices API & NoticesView', () => {
  const originalAdapter = http.defaults.adapter

  beforeEach(() => {
    setActivePinia(createPinia())
    resetHttpAuth()
  })

  afterEach(() => {
    http.defaults.adapter = originalAdapter
    vi.restoreAllMocks()
  })

  it('sends Idempotency-Key header on publish and supports independent read/ack endpoints', async () => {
    const capturedRequests: Array<{ method?: string; url?: string; headers?: Record<string, unknown> }> = []

    http.defaults.adapter = async (config) => {
      capturedRequests.push({
        method: config.method?.toUpperCase(),
        url: config.url,
        headers: config.headers?.toJSON ? config.headers.toJSON() : (config.headers as Record<string, unknown>),
      })
      if (config.url === '/api/v1/action-drafts') {
        return { data: sampleDraft(), status: 201, statusText: 'Created', headers: {}, config }
      }
      if (config.url === `/api/v1/action-drafts/${DRAFT_ID}/confirmations`) {
        return { data: sampleConfirmation('PENDING'), status: 201, statusText: 'Created', headers: {}, config }
      }
      if (config.url === `/api/v1/notices/${NOTICE_ID}/deliveries`) {
        const resp: PublishNoticeDeliveryResponse = {
          replayed: false,
          receiptId: RECEIPT_ID,
          notice: {
            noticeId: NOTICE_ID,
            kind: 'WARNING',
            title: '东校区暴雨黄色预警',
            issuedBy: ADMIN_ID,
            issuedByName: '李华',
            firstPublishedAt: '2026-12-05T08:06:00Z',
            version: 1,
          },
          delivery: {
            deliveryId: DELIVERY_ID,
            noticeId: NOTICE_ID,
            seq: 1,
            kind: 'INITIAL',
            parentDeliveryId: null,
            title: '东校区暴雨黄色预警',
            body: '请远离低洼积水路段。',
            needsAck: true,
            confirmationId: CONF_ID,
            publishedBy: ADMIN_ID,
            publishedByName: '李华',
            publishedAt: '2026-12-05T08:06:00Z',
            campusIds: [EAST_ID],
            targetRoles: ['RESPONDER', 'STUDENT_STAFF'],
            totalRecipients: 2,
            readCount: 0,
            acknowledgedCount: 0,
          },
        }
        return { data: resp, status: 201, statusText: 'Created', headers: {}, config }
      }
      if (config.url === `/api/v1/inbox/${DELIVERY_ID}/read`) {
        return {
          data: {
            deliveryId: DELIVERY_ID,
            noticeId: NOTICE_ID,
            needsAck: true,
            readAt: '2026-12-05T08:10:00Z',
            acknowledgedAt: null,
          },
          status: 200,
          statusText: 'OK',
          headers: {},
          config,
        }
      }
      if (config.url === `/api/v1/inbox/${DELIVERY_ID}/acknowledgement`) {
        return {
          data: {
            deliveryId: DELIVERY_ID,
            noticeId: NOTICE_ID,
            needsAck: true,
            readAt: '2026-12-05T08:10:00Z',
            acknowledgedAt: '2026-12-05T08:12:00Z',
          },
          status: 200,
          statusText: 'OK',
          headers: {},
          config,
        }
      }
      if (config.url === '/api/v1/notices') {
        const list: NoticeListResponse = { page: 1, size: 20, total: 0, items: [] }
        return { data: list, status: 200, statusText: 'OK', headers: {}, config }
      }
      if (config.url === `/api/v1/notices/${NOTICE_ID}/deliveries/${DELIVERY_ID}/recipients`) {
        const rec: DeliveryRecipientsResponse = {
          noticeId: NOTICE_ID,
          deliveryId: DELIVERY_ID,
          seq: 1,
          needsAck: true,
          totalRecipients: 2,
          readCount: 1,
          acknowledgedCount: 0,
          page: 1,
          size: 50,
          total: 2,
          items: [],
        }
        return { data: rec, status: 200, statusText: 'OK', headers: {}, config }
      }
      throw new Error(`Unexpected URL: ${config.url}`)
    }

    const draft = await createActionDraft(
      {
        actionType: 'PUBLISH_NOTICE',
        payload: sampleDraft().currentPayload,
      },
      'draft-key-1',
    )
    expect(draft.targetRef).toBe(NOTICE_ID)

    const conf = await confirmActionDraft(DRAFT_ID, { revisionNo: 1, expectedTargetVersion: 0 })
    expect(conf.status).toBe('PENDING')

    const pub = await publishNoticeDelivery(
      NOTICE_ID,
      { deliveryKind: 'INITIAL', confirmationId: CONF_ID, expectedNoticeVersion: 0 },
      'publish-key-123',
    )
    expect(pub.receiptId).toBe(RECEIPT_ID)
    expect(capturedRequests.find((r) => r.url === `/api/v1/notices/${NOTICE_ID}/deliveries`)?.headers?.['Idempotency-Key']).toBe('publish-key-123')

    await fetchNotices({ campusId: EAST_ID })
    await fetchDeliveryRecipients(NOTICE_ID, DELIVERY_ID, { status: 'READ_UNACKED' })

    const readReceipt = await markInboxRead(DELIVERY_ID)
    expect(readReceipt.readAt).toBe('2026-12-05T08:10:00Z')
    expect(readReceipt.acknowledgedAt).toBeNull()

    const ackReceipt = await acknowledgeInboxDelivery(DELIVERY_ID)
    expect(ackReceipt.acknowledgedAt).toBe('2026-12-05T08:12:00Z')
  })

  it('guides DUTY_ADMIN through draft preview, confirmation, and idempotent publish in NoticesView', async () => {
    const authStore = useAuthStore()
    authStore.accessToken = 'cw_admin_east'
    authStore.actor = {
      accountId: ADMIN_ID,
      login: 'admin.east',
      displayName: '李华（东校区值班管理员）',
      role: 'DUTY_ADMIN',
      homeCampus: { id: EAST_ID, code: 'EAST', name: '东校区', timeZone: 'Asia/Shanghai', directoryVersion: 1 },
      authorizedCampuses: [
        { id: EAST_ID, code: 'EAST', name: '东校区', timeZone: 'Asia/Shanghai', directoryVersion: 1 },
      ],
      entries: [],
      sessionExpiresAt: '2026-12-06T00:00:00Z',
    }
    authStore.managedCampuses = authStore.actor.authorizedCampuses
    authStore.selectedCampusId = EAST_ID

    let draftState = sampleDraft()
    let confState: ActionConfirmationResponse | null = null

    http.defaults.adapter = async (config) => {
      if (config.url === '/api/v1/notices' && config.method === 'get') {
        const list: NoticeListResponse = { page: 1, size: 20, total: 0, items: [] }
        return { data: list, status: 200, statusText: 'OK', headers: {}, config }
      }
      if (config.url === '/api/v1/action-drafts' && config.method === 'post') {
        return { data: draftState, status: 201, statusText: 'Created', headers: {}, config }
      }
      if (config.url === `/api/v1/action-drafts/${DRAFT_ID}` && config.method === 'get') {
        return {
          data: { ...draftState, latestConfirmation: confState },
          status: 200,
          statusText: 'OK',
          headers: {},
          config,
        }
      }
      if (config.url === `/api/v1/action-drafts/${DRAFT_ID}/confirmations` && config.method === 'post') {
        confState = sampleConfirmation('PENDING')
        draftState = { ...draftState, status: 'CONFIRMED', latestConfirmation: confState }
        return { data: confState, status: 201, statusText: 'Created', headers: {}, config }
      }
      if (config.url === `/api/v1/notices/${NOTICE_ID}/deliveries` && config.method === 'post') {
        confState = sampleConfirmation('EXECUTED')
        draftState = { ...draftState, status: 'EXECUTED', latestConfirmation: confState }
        const resp: PublishNoticeDeliveryResponse = {
          replayed: false,
          receiptId: RECEIPT_ID,
          notice: {
            noticeId: NOTICE_ID,
            kind: 'WARNING',
            title: '东校区暴雨黄色预警',
            issuedBy: ADMIN_ID,
            issuedByName: '李华',
            firstPublishedAt: '2026-12-05T08:06:00Z',
            version: 1,
          },
          delivery: {
            deliveryId: DELIVERY_ID,
            noticeId: NOTICE_ID,
            seq: 1,
            kind: 'INITIAL',
            parentDeliveryId: null,
            title: '东校区暴雨黄色预警',
            body: '请远离低洼积水路段。',
            needsAck: true,
            confirmationId: CONF_ID,
            publishedBy: ADMIN_ID,
            publishedByName: '李华',
            publishedAt: '2026-12-05T08:06:00Z',
            campusIds: [EAST_ID],
            targetRoles: ['RESPONDER', 'STUDENT_STAFF'],
            totalRecipients: 2,
            readCount: 0,
            acknowledgedCount: 0,
          },
        }
        return { data: resp, status: 201, statusText: 'Created', headers: {}, config }
      }
      if (config.url === `/api/v1/confirmations/${CONF_ID}` && config.method === 'get') {
        return { data: confState ?? sampleConfirmation('PENDING'), status: 200, statusText: 'OK', headers: {}, config }
      }
      if (config.url === `/api/v1/notices/${NOTICE_ID}/deliveries` && config.method === 'get') {
        const deliveries: NoticeDeliveriesResponse = {
          notice: {
            noticeId: NOTICE_ID,
            kind: 'WARNING',
            title: '东校区暴雨黄色预警',
            issuedBy: ADMIN_ID,
            issuedByName: '李华',
            firstPublishedAt: '2026-12-05T08:06:00Z',
            version: 1,
          },
          items: [],
        }
        return { data: deliveries, status: 200, statusText: 'OK', headers: {}, config }
      }
      throw new Error(`Unexpected request: ${config.method} ${config.url}`)
    }

    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/notices', component: NoticesView },
        { path: '/login', component: { template: '<div />' } },
      ],
    })
    await router.push('/notices')
    await router.isReady()

    const wrapper = mount(NoticesView, {
      global: {
        plugins: [router],
      },
    })
    await flushPromises()

    // Step 1: Save draft & preview recipients
    const saveBtn = wrapper
      .findAll('button')
      .find((b) => b.text().includes('保存草案并预览收件名单'))
    expect(saveBtn).toBeTruthy()
    await saveBtn!.trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('student.east1')
    expect(wrapper.text()).toContain('responder.east1')
    expect(wrapper.text()).toContain('交集共 2 人')

    // Step 2: Confirm draft
    const confirmBtn = wrapper
      .findAll('button')
      .find((b) => b.text().includes('确认正文与名单'))
    expect(confirmBtn).toBeTruthy()
    await confirmBtn!.trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain(CONF_ID)

    // Step 3: Publish formally
    const publishBtn = wrapper.findAll('button').find((b) => b.text().includes('正式发布通知'))
    expect(publishBtn).toBeTruthy()
    await publishBtn!.trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain(RECEIPT_ID)
    expect(wrapper.text()).toContain('唯一执行回执已落库')
  })
})
