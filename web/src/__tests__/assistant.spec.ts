import { afterEach, describe, expect, it, vi } from 'vitest'
import { http } from '@/api/http'
import {
  confirmTaskDispatchDraft,
  dismissActionDraft,
  executeIncidentTaskDispatch,
  extractRunIdFromLocation,
  fetchActionDrafts,
  fetchCampusResponders,
  fetchTasks,
  runAssistantJson,
  runAssistantStream,
  type AssistantRunResponse,
} from '@/api/assistant'

const RUN_ID = '10000000-0000-4000-8000-000000000001'
const INCIDENT_ID = 'cccccccc-cccc-4ccc-8ccc-000000000001'
const EAST_ID = '11111111-1111-4111-8111-000000000001'
const DRAFT_ID = '55555555-5555-4555-8555-000000000010'
const CONF_ID = '77777777-7777-4777-8777-000000000010'

function makeSampleRun(overrides?: Partial<AssistantRunResponse>): AssistantRunResponse {
  return {
    runId: RUN_ID,
    actorId: '22222222-2222-4222-8222-000000000002',
    parentRunId: null,
    contextType: 'INCIDENT',
    contextId: INCIDENT_ID,
    campusId: EAST_ID,
    mode: 'DRAFT_TASKS',
    status: 'COMPLETED',
    summaryText: '已生成包含 2 项任务建议的派发草案（正式任务增量为 0）。',
    missingFacts: [],
    verifiedMaterials: [],
    toolCalls: [],
    generatedDraftIds: [DRAFT_ID],
    modelName: 'deterministic-assistant-v1',
    promptVersion: 'assistant-s06-v1',
    usage: { promptTokens: 200, completionTokens: 110 },
    failureStep: null,
    errorCode: null,
    errorMessage: null,
    createdAt: '2026-12-05T09:00:00Z',
    completedAt: '2026-12-05T09:00:03Z',
    ...overrides,
  }
}

function makeSplitStream(payloadText: string, cutIndex: number, failAfterFirst = false) {
  const bytes = new TextEncoder().encode(payloadText)
  let step = 0
  return new ReadableStream<Uint8Array>({
    pull(controller) {
      if (step === 0) {
        step += 1
        controller.enqueue(bytes.slice(0, cutIndex))
        return
      }
      if (failAfterFirst) {
        controller.error(new Error('Simulated stream disconnect'))
        return
      }
      if (step === 1) {
        step += 1
        controller.enqueue(bytes.slice(cutIndex))
        return
      }
      controller.close()
    },
  })
}

afterEach(() => {
  vi.restoreAllMocks()
})

describe('web assistant & task dispatch API client (S06)', () => {
  it('extracts runId from Location header', () => {
    expect(extractRunIdFromLocation(`/api/v1/assistant/runs/${RUN_ID}`)).toBe(RUN_ID)
    expect(extractRunIdFromLocation('/api/v1/tasks/123')).toBeNull()
  })

  it('streams UTF-8 SSE delta chunks and resolves persisted run via GET', async () => {
    const sse =
      `event: delta\ndata: {"runId":"${RUN_ID}","content":"已完成东校区积水整理，"}\n\n` +
      `event: delta\ndata: {"runId":"${RUN_ID}","content":"并拟定 2 项任务草案。"}\n\n` +
      `event: done\ndata: {"runId":"${RUN_ID}","status":"COMPLETED","replayed":false,"generatedDraftIds":["${DRAFT_ID}"]}\n\n`

    const mockFetch: typeof fetch = vi.fn<typeof fetch>().mockResolvedValue(
      new Response(makeSplitStream(sse, 74), {
        status: 200,
        headers: {
          'Content-Type': 'text/event-stream; charset=utf-8',
          Location: `/api/v1/assistant/runs/${RUN_ID}`,
        },
      }),
    )

    const sampleRun = makeSampleRun()
    const fetchRunImpl = vi
      .fn<(runId: string) => Promise<AssistantRunResponse>>()
      .mockResolvedValue(sampleRun)
    const deltas: string[] = []

    const res = await runAssistantStream(
      { contextType: 'INCIDENT', contextId: INCIDENT_ID, mode: 'DRAFT_TASKS' },
      {
        token: 'admin-token',
        idempotencyKey: 's06-sse-1',
        fetchImpl: mockFetch,
        fetchRunImpl,
        onDelta: (chunk) => deltas.push(chunk),
      },
    )

    expect(deltas.join('')).toBe('已完成东校区积水整理，并拟定 2 项任务草案。')
    expect(res.terminalEvent).toBe('done')
    expect(res.recoveredAfterDisconnect).toBe(false)
    expect(res.run.generatedDraftIds).toEqual([DRAFT_ID])
  })

  it('recovers persisted run via Location when SSE stream drops mid-flight', async () => {
    const sse = `event: delta\ndata: {"runId":"${RUN_ID}","content":"半截内容"}\n\n`
    const mockFetch: typeof fetch = vi.fn<typeof fetch>().mockResolvedValue(
      new Response(makeSplitStream(sse, 35, true), {
        status: 200,
        headers: {
          'Content-Type': 'text/event-stream; charset=utf-8',
          Location: `/api/v1/assistant/runs/${RUN_ID}`,
        },
      }),
    )

    const fetchRunImpl = vi
      .fn<(runId: string) => Promise<AssistantRunResponse>>()
      .mockResolvedValue(makeSampleRun({ status: 'FAILED', failureStep: 'search_active_clauses' }))

    const res = await runAssistantStream(
      { contextType: 'INCIDENT', contextId: INCIDENT_ID, mode: 'DRAFT_TASKS' },
      {
        token: 'admin-token',
        fetchImpl: mockFetch,
        fetchRunImpl,
      },
    )

    expect(res.recoveredAfterDisconnect).toBe(true)
    expect(res.run.status).toBe('FAILED')
    expect(res.run.failureStep).toBe('search_active_clauses')
  })

  it('calls JSON fallback, responder directory, draft queue/dismissal/confirmation, and batch dispatch endpoints', async () => {
    const getSpy = vi
      .spyOn(http, 'get')
      .mockResolvedValueOnce({
        data: { campusId: EAST_ID, campusCode: 'EAST', campusName: '东校区', directoryVersion: 1, items: [] },
      })
      .mockResolvedValueOnce({ data: { page: 1, size: 20, total: 0, items: [] } })
      .mockResolvedValueOnce({ data: { page: 1, size: 20, total: 0, items: [] } })

    const postSpy = vi
      .spyOn(http, 'post')
      .mockResolvedValueOnce({ data: makeSampleRun() })
      .mockResolvedValueOnce({ data: { draftId: DRAFT_ID, status: 'DISMISSED' } })
      .mockResolvedValueOnce({ data: { confirmationId: CONF_ID, status: 'PENDING' } })
      .mockResolvedValueOnce({
        data: {
          replayed: false,
          receiptId: '88888888-8888-4888-8888-000000000010',
          confirmationId: CONF_ID,
          incidentId: INCIDENT_ID,
          incidentPhase: 'IN_PROGRESS',
          incidentVersion: 4,
          dispatchedAt: '2026-12-05T09:05:00Z',
          tasks: [],
        },
      })

    const responders = await fetchCampusResponders(EAST_ID)
    expect(responders.campusCode).toBe('EAST')

    const queue = await fetchActionDrafts({ origin: 'ASSISTANT' })
    expect(queue.total).toBe(0)

    const tasks = await fetchTasks({ incidentId: INCIDENT_ID })
    expect(tasks.total).toBe(0)

    const run = await runAssistantJson(
      { contextType: 'INCIDENT', contextId: INCIDENT_ID, mode: 'DRAFT_TASKS' },
      'json-key-1',
    )
    expect(run.runId).toBe(RUN_ID)

    const dismissed = await dismissActionDraft(DRAFT_ID, 1, '无需执行')
    expect(dismissed.status).toBe('DISMISSED')

    const conf = await confirmTaskDispatchDraft(DRAFT_ID, 1, 3, ['task-item-1', 'task-item-2'], 'conf-1')
    expect(conf.confirmationId).toBe(CONF_ID)

    const dispatched = await executeIncidentTaskDispatch(INCIDENT_ID, CONF_ID, 3, 'disp-1')
    expect(dispatched.incidentPhase).toBe('IN_PROGRESS')

    expect(getSpy).toHaveBeenCalledTimes(3)
    expect(postSpy).toHaveBeenCalledWith(
      `/api/v1/incidents/${INCIDENT_ID}/dispatches`,
      { confirmationId: CONF_ID, expectedIncidentVersion: 3 },
      { headers: { 'Idempotency-Key': 'disp-1' } },
    )
  })
})
