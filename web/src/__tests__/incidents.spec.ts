import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { ApiError, http, resetHttpAuth } from '@/api/http'
import {
  confirmRiskDecisionDraft,
  createRiskDecisionDraft,
  executeRiskDecision,
  fetchIncidentDetail,
  fetchIncidents,
  fetchReportDetail,
  fetchReports,
  reviewReport,
  updateIncidentPrimaryWarning,
  type ExecuteRiskDecisionResponse,
  type IncidentDetailResponse,
  type IncidentListResponse,
  type ReportDetailResponse,
  type ReportListResponse,
  type ReviewReportResponse,
  type RiskActionConfirmationResponse,
  type RiskActionDraftResponse,
} from '@/api/incidents'
import { useAuthStore } from '@/stores/auth'
import IncidentsView from '@/views/IncidentsView.vue'

const EAST_ID = '11111111-1111-4111-8111-000000000001'
const ADMIN_ID = '22222222-2222-4222-8222-000000000002'
const STUDENT_ID = '22222222-2222-4222-8222-000000000004'
const REPORT_ID = 'aaaaaaaa-aaaa-4aaa-8aaa-000000000001'
const INCIDENT_ID = 'cccccccc-cccc-4ccc-8ccc-000000000001'
const DRAFT_ID = '55555555-5555-4555-8555-000000000011'
const CONF_ID = '77777777-7777-4777-8777-000000000011'
const RECEIPT_ID = '88888888-8888-4888-8888-000000000011'
const DECISION_ID = 'dddddddd-dddd-4ddd-8ddd-000000000011'

function sampleReportDetail(status: 'PENDING_REVIEW' | 'ACCEPTED' = 'PENDING_REVIEW'): ReportDetailResponse {
  return {
    reportId: REPORT_ID,
    reporterId: STUDENT_ID,
    reporterName: '陈晨（东校区学生）',
    occurredCampusId: EAST_ID,
    occurredCampusCode: 'EAST',
    occurredCampusName: '东校区',
    location: '东门地下通道北口',
    description: '强降雨导致积水漫过排水沟。',
    observedAt: null,
    submittedAt: '2026-12-05T08:30:00Z',
    sourceDelivery: null,
    reviewStatus: status,
    reviewReason: status === 'ACCEPTED' ? '开立事件受理' : null,
    reviewedBy: status === 'ACCEPTED' ? ADMIN_ID : null,
    reviewedByName: status === 'ACCEPTED' ? '李华（东校区值班管理员）' : null,
    reviewedAt: status === 'ACCEPTED' ? '2026-12-05T08:35:00Z' : null,
    currentLink:
      status === 'ACCEPTED'
        ? {
            linkId: 'bbbbbbbb-bbbb-4bbb-8bbb-000000000001',
            incidentId: INCIDENT_ID,
            incidentCampusId: EAST_ID,
            incidentPhase: 'ACCEPTED',
            currentRisk: null,
            linkedAt: '2026-12-05T08:35:00Z',
            reason: '开立事件受理',
          }
        : null,
    attachments: [],
    supplements: [],
    version: status === 'ACCEPTED' ? 2 : 1,
  }
}

function sampleIncidentDetail(risk: 'HIGH' | null = null, version = 1): IncidentDetailResponse {
  return {
    incidentId: INCIDENT_ID,
    campusId: EAST_ID,
    campusCode: 'EAST',
    campusName: '东校区',
    locationSummary: '东门地下通道北口',
    phase: 'ACCEPTED',
    currentRisk: risk,
    primaryWarning: null,
    acceptedAt: '2026-12-05T08:35:00Z',
    acceptedBy: ADMIN_ID,
    acceptedByName: '李华（东校区值班管理员）',
    intakeReportId: REPORT_ID,
    firstReportedAt: '2026-12-05T08:30:00Z',
    predecessorId: null,
    relationKind: null,
    version,
    linkedReports: [
      {
        linkId: 'bbbbbbbb-bbbb-4bbb-8bbb-000000000001',
        reportId: REPORT_ID,
        reporterId: STUDENT_ID,
        reporterName: '陈晨（东校区学生）',
        location: '东门地下通道北口',
        description: '强降雨导致积水漫过排水沟。',
        observedAt: null,
        submittedAt: '2026-12-05T08:30:00Z',
        sourceDeliveryId: null,
        sourceNoticeId: null,
        sourceNoticeTitle: null,
        linkedAt: '2026-12-05T08:35:00Z',
        linkReason: '开立事件受理',
        attachments: [],
        supplements: [],
      },
    ],
    riskDecisions:
      risk === 'HIGH'
        ? [
            {
              decisionId: DECISION_ID,
              incidentId: INCIDENT_ID,
              previousRisk: null,
              newRisk: 'HIGH',
              facts: '积水深度约35cm',
              basisRefs: [],
              reason: '阻断主通道通行',
              confirmationId: CONF_ID,
              decidedBy: ADMIN_ID,
              decidedByName: '李华（东校区值班管理员）',
              decidedAt: '2026-12-05T08:40:00Z',
            },
          ]
        : [],
  }
}

describe('incidents API client (S04)', () => {
  afterEach(() => {
    vi.restoreAllMocks()
    resetHttpAuth()
  })

  it('calls report review, primary warning, and 2-step confirmed risk decision endpoints with headers', async () => {
    const getSpy = vi.spyOn(http, 'get').mockImplementation(async (url) => {
      if (url === '/api/v1/reports') {
        const res: ReportListResponse = { page: 1, size: 20, total: 0, items: [] }
        return { data: res }
      }
      if (url === `/api/v1/reports/${REPORT_ID}`) {
        return { data: sampleReportDetail() }
      }
      if (url === '/api/v1/incidents') {
        const res: IncidentListResponse = { page: 1, size: 20, total: 0, items: [] }
        return { data: res }
      }
      return { data: sampleIncidentDetail() }
    })

    const postSpy = vi.spyOn(http, 'post').mockImplementation(async (url) => {
      if (url === `/api/v1/reports/${REPORT_ID}/reviews`) {
        const res: ReviewReportResponse = {
          replayed: false,
          decision: 'ACCEPT_NEW_INCIDENT',
          report: sampleReportDetail('ACCEPTED'),
          incident: null,
        }
        return { data: res }
      }
      if (url === '/api/v1/action-drafts') {
        const res: RiskActionDraftResponse = {
          draftId: DRAFT_ID,
          origin: 'MANUAL',
          actionType: 'SET_RISK_LEVEL',
          targetRef: INCIDENT_ID,
          status: 'DRAFT',
          currentRevisionNo: 1,
          authorId: ADMIN_ID,
          createdAt: '2026-12-05T08:38:00Z',
          updatedAt: '2026-12-05T08:38:00Z',
          currentPayload: { newRisk: 'HIGH', facts: '积水35cm', basisRefs: [], reason: '阻断通行' },
          revisions: [],
          audiencePreview: null,
          latestConfirmation: null,
        }
        return { data: res }
      }
      if (url === `/api/v1/action-drafts/${DRAFT_ID}/confirmations`) {
        const res: RiskActionConfirmationResponse = {
          confirmationId: CONF_ID,
          actorId: ADMIN_ID,
          actionType: 'SET_RISK_LEVEL',
          targetRef: INCIDENT_ID,
          expectedTargetVersion: 1,
          draftId: DRAFT_ID,
          revisionNo: 1,
          reviewedDigest: 'dig',
          audienceDigest: null,
          confirmedAt: '2026-12-05T08:39:00Z',
          status: 'PENDING',
          staleReasons: [],
          reviewedSnapshot: {
            payload: { newRisk: 'HIGH', facts: '积水35cm', basisRefs: [], reason: '阻断通行' },
            incidentId: INCIDENT_ID,
            incidentCampusId: EAST_ID,
            incidentPhase: 'ACCEPTED',
            previousRisk: null,
            incidentVersion: 1,
          },
          receipt: null,
        }
        return { data: res }
      }
      const execRes: ExecuteRiskDecisionResponse = {
        replayed: false,
        receiptId: RECEIPT_ID,
        decision: sampleIncidentDetail('HIGH', 2).riskDecisions[0]!,
        incident: {
          incidentId: INCIDENT_ID,
          campusId: EAST_ID,
          campusCode: 'EAST',
          campusName: '东校区',
          locationSummary: '东门地下通道北口',
          phase: 'ACCEPTED',
          currentRisk: 'HIGH',
          primaryWarningId: null,
          primaryWarningTitle: null,
          acceptedAt: '2026-12-05T08:35:00Z',
          acceptedBy: ADMIN_ID,
          acceptedByName: '李华',
          intakeReportId: REPORT_ID,
          firstReportedAt: '2026-12-05T08:30:00Z',
          reportCount: 1,
          riskDecisionCount: 1,
          version: 2,
        },
      }
      return { data: execRes }
    })

    const putSpy = vi
      .spyOn(http, 'put')
      .mockResolvedValue({ data: sampleIncidentDetail(null, 2) })

    await fetchReports({ campusId: EAST_ID })
    await fetchReportDetail(REPORT_ID)
    await reviewReport(
      REPORT_ID,
      { decision: 'ACCEPT_NEW_INCIDENT', expectedVersion: 1, reason: '受理' },
      'rev-key-1',
    )
    await fetchIncidents({ campusId: EAST_ID })
    await fetchIncidentDetail(INCIDENT_ID)
    await updateIncidentPrimaryWarning(INCIDENT_ID, { primaryWarningId: null, expectedVersion: 1 })
    const draft = await createRiskDecisionDraft(INCIDENT_ID, {
      newRisk: 'HIGH',
      facts: '积水35cm',
      basisRefs: [],
      reason: '阻断通行',
    })
    const conf = await confirmRiskDecisionDraft(draft.draftId, 1, 1)
    const exec = await executeRiskDecision(
      INCIDENT_ID,
      { confirmationId: conf.confirmationId, expectedIncidentVersion: 1 },
      'risk-key-1',
    )

    expect(getSpy).toHaveBeenCalledTimes(4)
    expect(putSpy).toHaveBeenCalledWith(
      `/api/v1/incidents/${INCIDENT_ID}/primary-warning`,
      expect.objectContaining({ primaryWarningId: null, expectedVersion: 1 }),
    )
    expect(postSpy).toHaveBeenCalledWith(
      `/api/v1/incidents/${INCIDENT_ID}/risk-decisions`,
      { confirmationId: CONF_ID, expectedIncidentVersion: 1 },
      { headers: { 'Idempotency-Key': 'risk-key-1' } },
    )
    expect(exec.decision.newRisk).toBe('HIGH')
  })
})

describe('IncidentsView component (S04)', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
  })

  afterEach(() => {
    vi.restoreAllMocks()
    resetHttpAuth()
  })

  it('shows admin guard for unauthenticated users and loads queues for duty admins', async () => {
    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/incidents', component: IncidentsView },
        { path: '/login', component: { template: '<div>login</div>' } },
      ],
    })
    await router.push('/incidents')
    await router.isReady()

    const guestWrapper = mount(IncidentsView, { global: { plugins: [router] } })
    expect(guestWrapper.text()).toContain('需要值班管理员权限')

    const authStore = useAuthStore()
    authStore.accessToken = 'cw_admin'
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
      sessionExpiresAt: '2026-12-06T08:00:00Z',
    }
    authStore.selectedCampusId = EAST_ID

    vi.spyOn(http, 'get').mockImplementation(async (url) => {
      if (url === '/api/v1/reports') {
        return {
          data: {
            page: 1,
            size: 50,
            total: 1,
            items: [
              {
                reportId: REPORT_ID,
                reporterId: STUDENT_ID,
                reporterName: '陈晨（东校区学生）',
                occurredCampusId: EAST_ID,
                occurredCampusCode: 'EAST',
                occurredCampusName: '东校区',
                location: '东门地下通道北口',
                description: '强降雨导致积水漫过排水沟。',
                observedAt: null,
                submittedAt: '2026-12-05T08:30:00Z',
                sourceDeliveryId: null,
                sourceNoticeId: null,
                sourceNoticeTitle: null,
                sourceNoticeKind: null,
                reviewStatus: 'PENDING_REVIEW',
                reviewReason: null,
                reviewedAt: null,
                currentIncidentId: null,
                attachmentCount: 0,
                supplementCount: 0,
                version: 1,
              },
            ],
          },
        }
      }
      if (url === '/api/v1/incidents') {
        return { data: { page: 1, size: 50, total: 0, items: [] } }
      }
      if (url === '/api/v1/notices') {
        return { data: { page: 1, size: 50, total: 0, items: [] } }
      }
      return { data: sampleReportDetail() }
    })

    const adminWrapper = mount(IncidentsView, { global: { plugins: [router] } })
    await flushPromises()

    expect(adminWrapper.text()).toContain('东门地下通道北口')
    expect(adminWrapper.text()).toContain('待审核')

    // Verify stale confirmation / error banner rendering
    vi.spyOn(http, 'post').mockRejectedValueOnce(
      new ApiError('确认凭据已过期', { status: 409, code: 'STALE_CONFIRMATION', traceId: 't-stale' }),
    )
    const inspectBtn = adminWrapper.findAll('button').find((b) => b.text().includes('查看与审核'))
    await inspectBtn?.trigger('click')
    await flushPromises()
    expect(adminWrapper.text()).toContain('上报详情与审核办理')

    const submitReviewBtn = adminWrapper
      .findAll('button')
      .find((b) => b.text().includes('提交审核决定'))
    await submitReviewBtn?.trigger('click')
    await flushPromises()
    expect(adminWrapper.text()).toContain('STALE_CONFIRMATION')
  })
})
