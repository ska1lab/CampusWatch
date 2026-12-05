import { describe, expect, it } from 'vitest'
import {
  buildSubmitTaskFeedbackPayload,
  buildTaskDetailUrl,
  buildTasksQueryPath,
  canResponderSubmitFeedback,
  deriveFeedbackKindLabel,
  deriveReviewResultBadge,
  deriveTaskStatusBadge,
  findLatestRejectionReason,
  parseMobileTaskDetailResponse,
  parseMobileTaskListResponse,
  parseSubmitTaskFeedbackResponse,
  validateTaskFeedbackForm,
} from './task-model'

const SAMPLE_TASK_ID = '90000000-0000-4000-8000-000000000001'
const SAMPLE_FB_ID = 'f1000000-0000-4000-8000-000000000001'

function sampleRawDetail(overrides: Record<string, unknown> = {}) {
  return {
    taskId: SAMPLE_TASK_ID,
    incidentId: 'cccccccc-cccc-4ccc-8ccc-000000000001',
    requirementId: '91000000-0000-4000-8000-000000000001',
    campusId: '11111111-1111-4111-8111-000000000001',
    campusCode: 'EAST',
    campusName: '东校区',
    title: '东门通道警戒线布设',
    requirementDescription: '拉设警戒线并引导绕行北门',
    required: true,
    currentAssigneeId: '22222222-2222-4222-8222-000000000007',
    currentAssigneeLogin: 'responder.east1',
    currentAssigneeName: '赵强（东校区处置员）',
    status: 'ASSIGNED',
    acceptanceCriteria: '拉设警戒线并回传现场照片',
    sourceDraftItemId: 'draft:task-item-1',
    dispatchConfirmationId: '77777777-7777-4777-8777-000000000010',
    dispatchedBy: '22222222-2222-4222-8222-000000000002',
    dispatchedByName: '李华',
    dispatchedAt: '2026-12-05T09:05:00Z',
    version: 1,
    assignmentVersion: 1,
    cancelConfirmationId: null,
    replacesTaskId: null,
    requirementWaived: false,
    requirementWaivedAt: null,
    requirementWaiverReason: null,
    incidentSummary: {
      incidentId: 'cccccccc-cccc-4ccc-8ccc-000000000001',
      campusId: '11111111-1111-4111-8111-000000000001',
      campusCode: 'EAST',
      campusName: '东校区',
      locationSummary: '东门地下通道',
      phase: 'IN_PROGRESS',
      currentRisk: 'HIGH',
      primaryWarningTitle: '东校区暴雨黄色预警',
      acceptedAt: '2026-12-05T08:35:00Z',
    },
    attachments: [],
    basisCitations: [
      {
        clauseVersionId: '66666666-6666-4666-8666-000000000002',
        clauseId: '77777777-7777-4777-8777-000000000002',
        recordedMaterialRevision: 1,
        isCritical: true,
        supportedStatement: '依据东校区防汛预案第2条执行警戒与抽排',
        locator: '第2章 > 第2条',
        edition: '2026.1',
        sourceTitle: '东校区暴雨防汛应急预案',
      },
    ],
    feedbacks: [],
    ...overrides,
  }
}

describe('mobile task-model pure TS logic (S06 & S07)', () => {
  it('parses task list response and derives status badges', () => {
    const list = parseMobileTaskListResponse({
      page: 1,
      size: 20,
      total: 1,
      items: [
        {
          taskId: SAMPLE_TASK_ID,
          incidentId: 'cccccccc-cccc-4ccc-8ccc-000000000001',
          requirementId: '91000000-0000-4000-8000-000000000001',
          campusId: '11111111-1111-4111-8111-000000000001',
          campusCode: 'EAST',
          campusName: '东校区',
          incidentLocationSummary: '东门地下通道',
          incidentPhase: 'IN_PROGRESS',
          incidentRisk: 'HIGH',
          title: '东门通道警戒线布设',
          requirementDescription: '拉设警戒线并引导绕行北门',
          required: true,
          currentAssigneeId: '22222222-2222-4222-8222-000000000007',
          currentAssigneeLogin: 'responder.east1',
          currentAssigneeName: '赵强（东校区处置员）',
          status: 'ASSIGNED',
          acceptanceCriteria: '拉设警戒线并回传现场照片',
          sourceDraftItemId: 'draft:task-item-1',
          dispatchConfirmationId: '77777777-7777-4777-8777-000000000010',
          dispatchedAt: '2026-12-05T09:05:00Z',
          version: 1,
        },
      ],
    })

    expect(list.total).toBe(1)
    expect(list.items[0]?.title).toBe('东门通道警戒线布设')
    expect(deriveTaskStatusBadge(list.items[0]!.status)).toEqual({
      label: '已派发待响应',
      tagType: 'primary',
    })
    expect(deriveTaskStatusBadge('ACCEPTED').tagType).toBe('success')
    expect(deriveTaskStatusBadge('CANCELLED').tagType).toBe('danger')
  })

  it('parses task detail with historical basis citations, feedbacks, and reviews', () => {
    const detail = parseMobileTaskDetailResponse(
      sampleRawDetail({
        status: 'IN_PROGRESS',
        version: 3,
        feedbacks: [
          {
            feedbackId: SAMPLE_FB_ID,
            taskId: SAMPLE_TASK_ID,
            authorId: '22222222-2222-4222-8222-000000000007',
            authorName: '赵强（东校区处置员）',
            kind: 'FINAL_RESULT',
            content: '已拉设警戒线',
            assignmentVersion: 1,
            taskVersion: 2,
            submittedAt: '2026-12-05T09:15:00Z',
            attachments: [],
            review: {
              reviewId: 'e1000000-0000-4000-8000-000000000001',
              taskId: SAMPLE_TASK_ID,
              feedbackId: SAMPLE_FB_ID,
              adminId: '22222222-2222-4222-8222-000000000002',
              adminName: '李华',
              result: 'REJECT',
              reason: '请补拍北门绕行牌照片',
              reviewedAt: '2026-12-05T09:20:00Z',
            },
          },
        ],
      }),
    )

    expect(detail.basisCitations).toHaveLength(1)
    expect(detail.feedbacks).toHaveLength(1)
    expect(detail.feedbacks[0]?.review?.result).toBe('REJECT')
    expect(findLatestRejectionReason(detail)).toBe('请补拍北门绕行牌照片')
    expect(canResponderSubmitFeedback(detail)).toBe(true)
    expect(deriveFeedbackKindLabel('FINAL_RESULT')).toBe('最终结果（提交验收）')
    expect(deriveReviewResultBadge('ACCEPT').tagType).toBe('success')
    expect(deriveReviewResultBadge('REJECT').tagType).toBe('warning')
    expect(buildTaskDetailUrl(SAMPLE_TASK_ID)).toBe(`/pages/tasks/detail?taskId=${SAMPLE_TASK_ID}`)
    expect(buildTasksQueryPath({ status: 'ASSIGNED', page: 1, size: 20 })).toBe(
      '/api/v1/tasks?status=ASSIGNED&page=1&size=20',
    )
  })

  it('enforces submit-feedback eligibility matrix across task & incident states', () => {
    expect(canResponderSubmitFeedback(parseMobileTaskDetailResponse(sampleRawDetail({ status: 'ASSIGNED' })))).toBe(true)
    expect(canResponderSubmitFeedback(parseMobileTaskDetailResponse(sampleRawDetail({ status: 'IN_PROGRESS' })))).toBe(true)
    expect(canResponderSubmitFeedback(parseMobileTaskDetailResponse(sampleRawDetail({ status: 'SUBMITTED' })))).toBe(false)
    expect(canResponderSubmitFeedback(parseMobileTaskDetailResponse(sampleRawDetail({ status: 'ACCEPTED' })))).toBe(false)
    expect(canResponderSubmitFeedback(parseMobileTaskDetailResponse(sampleRawDetail({ status: 'CANCELLED' })))).toBe(false)
    expect(
      canResponderSubmitFeedback(
        parseMobileTaskDetailResponse(
          sampleRawDetail({
            status: 'ASSIGNED',
            incidentSummary: {
              incidentId: 'cccccccc-cccc-4ccc-8ccc-000000000001',
              campusId: '11111111-1111-4111-8111-000000000001',
              campusCode: 'EAST',
              campusName: '东校区',
              locationSummary: '东门地下通道',
              phase: 'CLOSED',
              currentRisk: 'HIGH',
              primaryWarningTitle: null,
              acceptedAt: '2026-12-05T08:35:00Z',
            },
          }),
        ),
      ),
    ).toBe(false)
  })

  it('validates feedback form, builds payload, and parses submit response', () => {
    expect(
      validateTaskFeedbackForm({
        kind: 'FINAL_RESULT',
        content: '   ',
        expectedTaskVersion: 1,
        attachmentIds: [],
      }),
    ).toBe('请填写现场处置进展或完成结果说明')

    expect(
      validateTaskFeedbackForm({
        kind: 'FINAL_RESULT',
        content: '已完成现场警戒与绕行指引',
        expectedTaskVersion: 1,
        attachmentIds: ['44444444-4444-4444-8444-000000000001'],
      }),
    ).toBeNull()

    const payload = buildSubmitTaskFeedbackPayload({
      kind: 'FINAL_RESULT',
      content: '  已完成现场警戒  ',
      expectedTaskVersion: 2,
      attachmentIds: ['44444444-4444-4444-8444-000000000001'],
    })
    expect(payload).toEqual({
      kind: 'FINAL_RESULT',
      content: '已完成现场警戒',
      expectedTaskVersion: 2,
      attachmentIds: ['44444444-4444-4444-8444-000000000001'],
    })

    const submitResp = parseSubmitTaskFeedbackResponse({
      replayed: false,
      feedback: {
        feedbackId: SAMPLE_FB_ID,
        taskId: SAMPLE_TASK_ID,
        authorId: '22222222-2222-4222-8222-000000000007',
        authorName: '赵强',
        kind: 'FINAL_RESULT',
        content: '已完成现场警戒',
        assignmentVersion: 1,
        taskVersion: 2,
        submittedAt: '2026-12-05T09:20:00Z',
        attachments: [],
        review: null,
      },
      task: sampleRawDetail({ status: 'SUBMITTED', version: 2 }),
    })
    expect(submitResp.replayed).toBe(false)
    expect(submitResp.task.status).toBe('SUBMITTED')
  })

  it('rejects malformed task payloads', () => {
    expect(() => parseMobileTaskListResponse({})).toThrow('协同任务列表响应不符合契约')
    expect(() => parseMobileTaskDetailResponse({ taskId: SAMPLE_TASK_ID })).toThrow(
      '协同任务详情响应不符合契约',
    )
    expect(() => parseSubmitTaskFeedbackResponse({})).toThrow('任务反馈提交响应不符合契约')
  })
})
