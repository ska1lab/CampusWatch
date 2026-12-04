import { afterEach, describe, expect, it, vi } from 'vitest'
import { http } from '@/api/http'
import {
  askKnowledgeQaJson,
  askKnowledgeQaStream,
  createQaConflictResolution,
  extractAnswerIdFromLocation,
  fetchKnowledgeQaAnswer,
  type QaAnswerResponse,
} from '@/api/qa'

const SAMPLE_ANSWER_ID = '99999999-9999-4999-8999-000000000001'
const SAMPLE_CLAUSE_ID = '66666666-6666-4666-8666-000000000001'

function makeSampleAnswer(overrides?: Partial<QaAnswerResponse>): QaAnswerResponse {
  return {
    answerId: SAMPLE_ANSWER_ID,
    askerId: '22222222-2222-4222-8222-000000000002',
    parentAnswerId: null,
    contextType: 'GENERAL',
    contextId: null,
    campusId: '11111111-1111-4111-8111-000000000001',
    effectiveCampusIds: ['11111111-1111-4111-8111-000000000001'],
    question: '东门地下通道暴雨积水怎么处置？',
    supplementFacts: {},
    retrievedAt: '2026-12-05T08:15:00Z',
    status: 'ANSWERED',
    answerText: '1. 暴雨预警颜色不能直接替代事件风险等级。',
    claims: [
      {
        claimNo: 1,
        statement: '暴雨预警颜色不能直接替代事件风险等级。',
        supported: true,
        evidenceStatus: 'SUPPORTED',
        citationIds: ['aaaaaaaa-aaaa-4aaa-8aaa-000000000001'],
      },
    ],
    citations: [
      {
        citationId: 'aaaaaaaa-aaaa-4aaa-8aaa-000000000001',
        claimNo: 1,
        chunkId: '88888888-8888-4888-8888-000000000001',
        clauseVersionId: SAMPLE_CLAUSE_ID,
        clauseId: '77777777-7777-4777-8777-000000000001',
        clauseKey: 'ART-1',
        versionId: '55555555-5555-4555-8555-000000000001',
        edition: '2026.1',
        sourceId: '44444444-4444-4444-8444-000000000001',
        sourceCode: 'FLOOD-EAST-PLAN',
        sourceTitle: '东校区暴雨防汛应急预案',
        publisher: '校园安全保卫处',
        locator: '第1章 > 第1条',
        clauseTitle: '第1条 预警颜色与事件定级分离',
        quotedRange: '0..20',
        startOffset: 0,
        endOffset: 20,
        quotedText: '暴雨预警颜色不能直接替代事件风险等级。',
        score: 0.91,
        conflictSide: null,
      },
    ],
    missingFacts: [],
    conflictSummary: null,
    conflictGroups: [],
    resolutions: [],
    modelName: 'deterministic-grounded-qa-v1',
    promptVersion: 'qa-grounded-v1',
    usage: { promptTokens: 120, completionTokens: 48 },
    errorCode: null,
    errorMessage: null,
    createdAt: '2026-12-05T08:15:00Z',
    ...overrides,
  }
}

function makeSplitUtf8Stream(payloadText: string, cutByteIndex: number, failAfterFirst = false) {
  const bytes = new TextEncoder().encode(payloadText)
  const first = bytes.slice(0, cutByteIndex)
  const rest = bytes.slice(cutByteIndex)
  let step = 0
  return new ReadableStream<Uint8Array>({
    pull(controller) {
      if (step === 0) {
        step += 1
        controller.enqueue(first)
        return
      }
      if (failAfterFirst) {
        controller.error(new Error('Simulated network disconnect'))
        return
      }
      if (step === 1) {
        step += 1
        controller.enqueue(rest)
        return
      }
      controller.close()
    },
  })
}

afterEach(() => {
  vi.restoreAllMocks()
})

describe('web qa API client (S05)', () => {
  it('extracts answerId cleanly from Location header', () => {
    expect(extractAnswerIdFromLocation(`/api/v1/knowledge/answers/${SAMPLE_ANSWER_ID}`)).toBe(
      SAMPLE_ANSWER_ID,
    )
    expect(extractAnswerIdFromLocation('/api/v1/other/123')).toBeNull()
    expect(extractAnswerIdFromLocation(null)).toBeNull()
  })

  it('streams UTF-8 multi-byte SSE chunks across chunk boundary and resolves authoritative GET answer', async () => {
    const ssePayload =
      `event: delta\ndata: {"answerId":"${SAMPLE_ANSWER_ID}","content":"暴雨预警颜色"}\n\n` +
      `event: delta\ndata: {"answerId":"${SAMPLE_ANSWER_ID}","content":"不能直接定级。"}\n\n` +
      `event: done\ndata: {"answerId":"${SAMPLE_ANSWER_ID}","status":"ANSWERED","replayed":false,"usage":{"promptTokens":120,"completionTokens":48}}\n\n`

    // Cut mid-way through a 3-byte Chinese UTF-8 sequence
    const mockFetch: typeof fetch = vi.fn<typeof fetch>().mockResolvedValue(
      new Response(makeSplitUtf8Stream(ssePayload, 81), {
        status: 200,
        headers: {
          'Content-Type': 'text/event-stream; charset=utf-8',
          Location: `/api/v1/knowledge/answers/${SAMPLE_ANSWER_ID}`,
        },
      }),
    )

    const sampleAnswer = makeSampleAnswer()
    const fetchAnswerImpl = vi
      .fn<(answerId: string) => Promise<QaAnswerResponse>>()
      .mockResolvedValue(sampleAnswer)
    const deltas: string[] = []
    let observedId = ''

    const result = await askKnowledgeQaStream(
      { question: '暴雨预警颜色能直接定级吗？', campusId: sampleAnswer.campusId },
      {
        token: 'demo-token',
        idempotencyKey: 'qa-sse-1',
        fetchImpl: mockFetch,
        fetchAnswerImpl,
        onAnswerId: (id) => {
          observedId = id
        },
        onDelta: (chunk) => {
          deltas.push(chunk)
        },
      },
    )

    expect(observedId).toBe(SAMPLE_ANSWER_ID)
    expect(deltas.join('')).toBe('暴雨预警颜色不能直接定级。')
    expect(result.terminalEvent).toBe('done')
    expect(result.recoveredAfterDisconnect).toBe(false)
    expect(result.answer.citations[0]?.clauseVersionId).toBe(SAMPLE_CLAUSE_ID)
    expect(fetchAnswerImpl).toHaveBeenCalledWith(SAMPLE_ANSWER_ID)
  })

  it('recovers persisted answer via GET when SSE stream disconnects after Location header', async () => {
    const ssePayload = `event: delta\ndata: {"answerId":"${SAMPLE_ANSWER_ID}","content":"半截预览"}\n\n`
    const mockFetch: typeof fetch = vi.fn<typeof fetch>().mockResolvedValue(
      new Response(makeSplitUtf8Stream(ssePayload, 40, true), {
        status: 200,
        headers: {
          'Content-Type': 'text/event-stream; charset=utf-8',
          Location: `/api/v1/knowledge/answers/${SAMPLE_ANSWER_ID}`,
        },
      }),
    )

    const sampleAnswer = makeSampleAnswer()
    const fetchAnswerImpl = vi
      .fn<(answerId: string) => Promise<QaAnswerResponse>>()
      .mockResolvedValue(sampleAnswer)

    const result = await askKnowledgeQaStream(
      { question: '暴雨处置' },
      {
        token: 'demo-token',
        fetchImpl: mockFetch,
        fetchAnswerImpl,
      },
    )

    expect(result.recoveredAfterDisconnect).toBe(true)
    expect(result.answer.answerId).toBe(SAMPLE_ANSWER_ID)
    expect(result.answer.status).toBe('ANSWERED')
    expect(fetchAnswerImpl).toHaveBeenCalledWith(SAMPLE_ANSWER_ID)
  })

  it('supports JSON fallback mode, GET answer lookup, and admin conflict resolution', async () => {
    const sampleAnswer = makeSampleAnswer({ status: 'CONFLICT' })
    const postSpy = vi.spyOn(http, 'post').mockResolvedValueOnce({ data: sampleAnswer })
    const getSpy = vi.spyOn(http, 'get').mockResolvedValueOnce({ data: sampleAnswer })

    const created = await askKnowledgeQaJson(
      { question: '是否立即断电？', campusId: sampleAnswer.campusId },
      'json-key-1',
    )
    expect(created.status).toBe('CONFLICT')
    expect(postSpy).toHaveBeenCalledWith(
      '/api/v1/knowledge/answers',
      { question: '是否立即断电？', campusId: sampleAnswer.campusId },
      { headers: { Accept: 'application/json', 'Idempotency-Key': 'json-key-1' } },
    )

    const fetched = await fetchKnowledgeQaAnswer(SAMPLE_ANSWER_ID)
    expect(fetched.answerId).toBe(SAMPLE_ANSWER_ID)
    expect(getSpy).toHaveBeenCalledWith(`/api/v1/knowledge/answers/${SAMPLE_ANSWER_ID}`)

    const resolution = {
      resolutionId: 'bbbbbbbb-bbbb-4bbb-8bbb-000000000001',
      answerId: SAMPLE_ANSWER_ID,
      adminId: '22222222-2222-4222-8222-000000000002',
      adminDisplayName: '李华',
      adoptedClauseVersionIds: [SAMPLE_CLAUSE_ID],
      reason: '先核实设备回路后再分级断电',
      decidedAt: '2026-12-05T08:20:00Z',
    }
    vi.spyOn(http, 'post').mockResolvedValueOnce({ data: resolution })
    const saved = await createQaConflictResolution(
      SAMPLE_ANSWER_ID,
      { adoptedClauseVersionIds: [SAMPLE_CLAUSE_ID], reason: '先核实设备回路后再分级断电' },
      'res-key-1',
    )
    expect(saved.resolutionId).toBe(resolution.resolutionId)
  })
})
