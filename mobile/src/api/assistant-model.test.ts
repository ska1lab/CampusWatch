import { describe, expect, it } from 'vitest'
import {
  buildReportFollowUpRequestBody,
  createAssistantStreamReducer,
  extractRunIdFromLocation,
  formatMissingFactsDraftReply,
  parseAssistantRunResponse,
} from './assistant-model'

const RUN_ID = '10000000-0000-4000-8000-000000000001'
const REPORT_ID = 'aaaaaaaa-aaaa-4aaa-8aaa-000000000001'

describe('mobile assistant-model pure TS logic (S06)', () => {
  it('reconstructs UTF-8 Chinese SSE chunks split mid-codepoint and handles done frame', () => {
    const payload
      = `event: delta\ndata: {"runId":"${RUN_ID}","content":"请补充教学楼具体楼层"}\n\n`
        + `event: delta\ndata: {"runId":"${RUN_ID}","content":"及是否可见明火。"}\n\n`
        + `event: done\ndata: {"runId":"${RUN_ID}","status":"NEEDS_CLARIFICATION","replayed":false}\n\n`

    const bytes = new TextEncoder().encode(payload)
    const reducer = createAssistantStreamReducer()
    reducer.applyLocationHeader(`/api/v1/assistant/runs/${RUN_ID}`)

    // Split inside a 3-byte Chinese UTF-8 sequence
    reducer.pushChunk(bytes.slice(0, 77))
    reducer.pushChunk(bytes.slice(77))
    reducer.flush()

    const snap = reducer.getSnapshot()
    expect(snap.runId).toBe(RUN_ID)
    expect(snap.previewText).toBe('请补充教学楼具体楼层及是否可见明火。')
    expect(snap.terminalEvent).toBe('done')
    expect(snap.errorCode).toBeNull()
  })

  it('captures single error terminal frame with failureStep for timeout recovery', () => {
    const payload = `event: error\ndata: {"runId":"${RUN_ID}","code":"TOOL_TIMEOUT","failureStep":"search_active_clauses","message":"检索超时"}\n\n`
    const bytes = new TextEncoder().encode(payload)
    const reducer = createAssistantStreamReducer()
    reducer.pushChunk(bytes)
    reducer.flush()

    const snap = reducer.getSnapshot()
    expect(snap.terminalEvent).toBe('error')
    expect(snap.errorCode).toBe('TOOL_TIMEOUT')
    expect(snap.failureStep).toBe('search_active_clauses')
  })

  it('builds REPORT_FOLLOW_UP payload, parses response, and formats reply template', () => {
    expect(extractRunIdFromLocation(`/api/v1/assistant/runs/${RUN_ID}`)).toBe(RUN_ID)
    expect(
      buildReportFollowUpRequestBody({
        reportId: REPORT_ID,
        instruction: '还缺什么信息？',
      }),
    ).toEqual({
      contextType: 'REPORT',
      contextId: REPORT_ID,
      mode: 'REPORT_FOLLOW_UP',
      instruction: '还缺什么信息？',
    })

    const detail = parseAssistantRunResponse({
      runId: RUN_ID,
      actorId: '22222222-2222-4222-8222-000000000004',
      parentRunId: null,
      contextType: 'REPORT',
      contextId: REPORT_ID,
      campusId: '11111111-1111-4111-8111-000000000001',
      mode: 'REPORT_FOLLOW_UP',
      status: 'NEEDS_CLARIFICATION',
      summaryText: '请补充具体楼层与是否可见明火',
      missingFacts: [
        { field: 'floorOrRoom', label: '具体楼宇与楼层', prompt: '请补充楼层', required: true },
        { field: 'visibleFlameOrSmoke', label: '是否可见明火', prompt: '是否有明火', required: true },
      ],
      verifiedMaterials: [],
      toolCalls: [
        {
          sequence: 1,
          toolName: 'get_report_summary',
          outcome: 'SUCCEEDED',
          errorCode: null,
          errorMessage: null,
          occurredAt: '2026-12-05T09:00:01Z',
        },
      ],
      generatedDraftIds: [],
      modelName: 'deterministic-assistant-v1',
      promptVersion: 'assistant-s06-v1',
      failureStep: null,
      errorCode: null,
      errorMessage: null,
      createdAt: '2026-12-05T09:00:00Z',
      completedAt: '2026-12-05T09:00:01Z',
    })

    expect(detail.status).toBe('NEEDS_CLARIFICATION')
    expect(detail.missingFacts).toHaveLength(2)
    expect(formatMissingFactsDraftReply(detail.missingFacts)).toBe(
      '具体楼宇与楼层：\n是否可见明火：',
    )
  })
})
