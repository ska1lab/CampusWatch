import { afterEach, describe, expect, it, vi } from 'vitest'
import {
  confirmActionDraft,
  createCloseIncidentDraft,
  createTaskCancellationDraft,
  executeIncidentClosure,
  executeTaskCancellation,
  fetchIncidentTimeline,
  reviewTask,
} from '@/api/closure'
import { http } from '@/api/http'

describe('S07 closure & task review API client', () => {
  afterEach(() => {
    vi.restoreAllMocks()
  })

  it('submits task review with Idempotency-Key header', async () => {
    const postSpy = vi.spyOn(http, 'post').mockResolvedValueOnce({
      data: {
        replayed: false,
        review: { reviewId: 'r-1', result: 'ACCEPT' },
        task: { taskId: 't-1', status: 'ACCEPTED', version: 3 },
      },
    })

    const res = await reviewTask(
      't-1',
      { feedbackId: 'fb-1', result: 'ACCEPT', reason: '验收通过', expectedTaskVersion: 2 },
      'key-rev-1',
    )

    expect(res.review.result).toBe('ACCEPT')
    expect(postSpy).toHaveBeenCalledWith(
      '/api/v1/tasks/t-1/reviews',
      { feedbackId: 'fb-1', result: 'ACCEPT', reason: '验收通过', expectedTaskVersion: 2 },
      { headers: { 'Idempotency-Key': 'key-rev-1' } },
    )
  })

  it('creates and executes CANCEL_AND_WAIVE confirmation with mandatory waiverReason and Idempotency-Key', async () => {
    const postSpy = vi
      .spyOn(http, 'post')
      .mockResolvedValueOnce({ data: { draftId: 'd-1', currentRevisionNo: 1 } })
      .mockResolvedValueOnce({ data: { confirmationId: 'c-1', status: 'PENDING' } })
      .mockResolvedValueOnce({
        data: {
          replayed: false,
          receiptId: 'rcpt-1',
          confirmationId: 'c-1',
          mode: 'CANCEL_AND_WAIVE',
          incidentVersion: 5,
        },
      })

    const draft = await createTaskCancellationDraft(
      'CANCEL_AND_WAIVE',
      't-2',
      {
        incidentId: 'inc-1',
        expectedIncidentVersion: 4,
        reason: '积水已自然排干',
        waiverReason: '双人核实确认无需继续履行',
      },
      '撤销并豁免',
      'key-d-1',
    )
    const conf = await confirmActionDraft(draft.draftId, 1, 1, [], 'key-c-1')
    const exec = await executeTaskCancellation(
      't-2',
      {
        mode: 'CANCEL_AND_WAIVE',
        confirmationId: conf.confirmationId,
        expectedIncidentVersion: 4,
        expectedTaskVersion: 1,
        waiverReason: '双人核实确认无需继续履行',
      },
      'key-exec-1',
    )

    expect(exec.mode).toBe('CANCEL_AND_WAIVE')
    expect(postSpy).toHaveBeenNthCalledWith(
      3,
      '/api/v1/tasks/t-2/cancellations',
      {
        mode: 'CANCEL_AND_WAIVE',
        confirmationId: 'c-1',
        expectedIncidentVersion: 4,
        expectedTaskVersion: 1,
        waiverReason: '双人核实确认无需继续履行',
      },
      { headers: { 'Idempotency-Key': 'key-exec-1' } },
    )
  })

  it('creates ZERO_TASK closure draft, executes closure, and fetches incident timeline', async () => {
    const postSpy = vi
      .spyOn(http, 'post')
      .mockResolvedValueOnce({ data: { draftId: 'd-close', currentRevisionNo: 1 } })
      .mockResolvedValueOnce({
        data: {
          replayed: false,
          receiptId: 'rcpt-close',
          confirmationId: 'c-close',
          closure: { mode: 'ZERO_TASK', incidentId: 'inc-fire' },
          incident: { incidentId: 'inc-fire', phase: 'CLOSED', version: 2 },
        },
      })
    const getSpy = vi.spyOn(http, 'get').mockResolvedValueOnce({
      data: {
        incidentId: 'inc-fire',
        phase: 'CLOSED',
        total: 2,
        items: [{ factId: 'f-1', kind: 'INCIDENT_CLOSED', summary: '人工确认事件结案（零任务结案）' }],
      },
    })

    await createCloseIncidentDraft(
      'inc-fire',
      {
        mode: 'ZERO_TASK',
        conclusion: '现场核实无明火',
        noTaskReason: '误报无需派工',
        verifiedEvidenceRefs: [{ title: '核查记录', summary: '无异常' }],
        attachmentIds: [],
      },
      '零任务结案',
    )
    const closed = await executeIncidentClosure(
      'inc-fire',
      { confirmationId: 'c-close', expectedIncidentVersion: 1 },
      'key-close-1',
    )
    const timeline = await fetchIncidentTimeline('inc-fire', { page: 1, size: 50 })

    expect(closed.incident.phase).toBe('CLOSED')
    expect(timeline.items).toHaveLength(1)
    expect(postSpy).toHaveBeenCalledTimes(2)
    expect(getSpy).toHaveBeenCalledWith('/api/v1/incidents/inc-fire/timeline', {
      params: { page: 1, size: 50 },
    })
  })
})
