import { describe, expect, it } from 'vitest'
import {
  buildCreateReportPayload,
  buildReportEntryUrl,
  canAddSupplement,
  deriveReviewStatusBadge,
  deriveRiskBadge,
  parseReportDetailResponse,
  parseReportListResponse,
  parseReportProgressResponse,
  parseWarningEntryQuery,
  validateCreateReportForm,
  validateSupplementForm,
} from './report-model'

describe('report-model pure TS contract logic (S04)', () => {
  it('validates missing locatable location/description and allows photo-free initial report', () => {
    expect(
      validateCreateReportForm({
        occurredCampusId: '',
        location: '东门',
        description: '积水',
      }),
    ).toContain('校区')

    expect(
      validateCreateReportForm({
        occurredCampusId: 'c1',
        location: '   ',
        description: '教学楼疑似有焦糊味',
      }),
    ).toContain('地点')

    expect(
      validateCreateReportForm({
        occurredCampusId: 'c1',
        location: '三教 308 走廊',
        description: '  ',
      }),
    ).toContain('描述')

    // Photo-free & warning-free initial report is valid
    expect(
      validateCreateReportForm({
        occurredCampusId: 'c1',
        location: '三教 308 走廊',
        description: '闻到焦糊味，暂无照片',
        sourceDeliveryId: null,
        attachmentIds: [],
      }),
    ).toBeNull()

    const payload = buildCreateReportPayload({
      occurredCampusId: ' c1 ',
      location: ' 三教 308 走廊 ',
      description: ' 闻到焦糊味 ',
    })
    expect(payload).toEqual({
      occurredCampusId: 'c1',
      location: '三教 308 走廊',
      description: '闻到焦糊味',
      sourceDeliveryId: null,
      attachmentIds: [],
    })
  })

  it('allows attachment-only follow-up supplement and blocks empty supplement', () => {
    expect(validateSupplementForm({ content: '  ', attachmentIds: [] })).not.toBeNull()
    expect(validateSupplementForm({ content: '', attachmentIds: ['file-1'] })).toBeNull()
    expect(validateSupplementForm({ content: '补充水位说明', attachmentIds: [] })).toBeNull()
    expect(canAddSupplement('NEEDS_INFO')).toBe(true)
    expect(canAddSupplement('ACCEPTED')).toBe(true)
    expect(canAddSupplement('DECLINED')).toBe(false)
  })

  it('round-trips warning entry URL query parameters for warning-initiated reports', () => {
    const url = buildReportEntryUrl({
      sourceDeliveryId: 'del-001',
      sourceTitle: '东校区暴雨黄色预警',
      campusId: 'east-1',
    })
    expect(url).toContain('/pages/report/index?')
    const queryString = url.split('?')[1] ?? ''
    const queryObj: Record<string, string> = {}
    for (const part of queryString.split('&')) {
      const [k, v] = part.split('=')
      if (k) {
        queryObj[k] = v ?? ''
      }
    }
    expect(parseWarningEntryQuery(queryObj)).toEqual({
      sourceDeliveryId: 'del-001',
      sourceTitle: '东校区暴雨黄色预警',
      campusId: 'east-1',
    })
  })

  it('parses report list, detail, and isolated personal progress responses strictly', () => {
    const list = parseReportListResponse({
      page: 1,
      size: 20,
      total: 1,
      items: [
        {
          reportId: 'r-1',
          reporterId: 'u-1',
          reporterName: '陈晨',
          occurredCampusId: 'east-1',
          occurredCampusCode: 'EAST',
          occurredCampusName: '东校区',
          location: '东门地下通道',
          description: '积水漫过脚踝',
          observedAt: null,
          submittedAt: '2026-12-05T08:30:00Z',
          sourceDeliveryId: 'del-1',
          sourceNoticeId: 'n-1',
          sourceNoticeTitle: '暴雨预警',
          sourceNoticeKind: 'WARNING',
          reviewStatus: 'ACCEPTED',
          reviewReason: '已受理',
          reviewedAt: '2026-12-05T08:35:00Z',
          currentIncidentId: 'inc-1',
          attachmentCount: 1,
          supplementCount: 0,
          version: 2,
        },
      ],
    })
    expect(list.items).toHaveLength(1)
    expect(list.items[0].sourceNoticeKind).toBe('WARNING')

    const detail = parseReportDetailResponse({
      reportId: 'r-1',
      reporterId: 'u-1',
      reporterName: '陈晨',
      occurredCampusId: 'east-1',
      occurredCampusCode: 'EAST',
      occurredCampusName: '东校区',
      location: '东门地下通道',
      description: '积水漫过脚踝',
      observedAt: null,
      submittedAt: '2026-12-05T08:30:00Z',
      sourceDelivery: {
        deliveryId: 'del-1',
        noticeId: 'n-1',
        noticeKind: 'WARNING',
        seq: 1,
        title: '暴雨预警',
        publishedAt: '2026-12-05T08:06:00Z',
      },
      reviewStatus: 'ACCEPTED',
      reviewReason: '已受理',
      reviewedBy: 'admin-1',
      reviewedByName: '李华',
      reviewedAt: '2026-12-05T08:35:00Z',
      currentLink: {
        linkId: 'link-1',
        incidentId: 'inc-1',
        incidentCampusId: 'east-1',
        incidentPhase: 'ACCEPTED',
        currentRisk: null,
        linkedAt: '2026-12-05T08:35:00Z',
        reason: '开立新案',
      },
      attachments: [],
      supplements: [],
      version: 2,
    })
    expect(detail.currentLink?.currentRisk).toBeNull()

    const progress = parseReportProgressResponse({
      reportId: 'r-1',
      occurredCampusId: 'east-1',
      occurredCampusName: '东校区',
      location: '东门地下通道',
      submittedAt: '2026-12-05T08:30:00Z',
      reviewStatus: 'ACCEPTED',
      reviewReason: '已受理',
      reviewedAt: '2026-12-05T08:35:00Z',
      supplementCount: 1,
      attachmentCount: 1,
      statusSummary: '您的上报已受理并进入事件跟踪（当前阶段：已受理，风险等级：待定级）',
      linkedIncident: {
        incidentId: 'inc-1',
        campusId: 'east-1',
        campusName: '东校区',
        phase: 'ACCEPTED',
        currentRisk: null,
        riskDecided: false,
        acceptedAt: '2026-12-05T08:35:00Z',
        primaryWarningTitle: '暴雨预警',
      },
    })
    expect(progress.linkedIncident?.riskDecided).toBe(false)
    expect(deriveReviewStatusBadge(progress.reviewStatus).tagType).toBe('success')
    expect(deriveRiskBadge(progress.linkedIncident?.currentRisk ?? null).label).toBe('待定级')
    expect(deriveRiskBadge('HIGH').tagType).toBe('danger')
  })
})
