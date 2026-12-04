import { describe, expect, it } from 'vitest'
import {
  buildQaClauseDetailUrl,
  buildQaRequestBody,
  createQaStreamReducer,
  extractAnswerIdFromLocation,
  findHeaderCaseInsensitive,
  formatQaStatusMeta,
  parseQaAnswerResponse,
} from './qa-model'

const ANSWER_ID = '99999999-9999-4999-8999-000000000001'
const CLAUSE_VER_ID = '66666666-6666-4666-8666-000000000001'

function encodeUtf8(text: string): Uint8Array {
  return new TextEncoder().encode(text)
}

function makeRawAnswer(status: string) {
  return {
    answerId: ANSWER_ID,
    askerId: '22222222-2222-4222-8222-000000000004',
    parentAnswerId: null,
    contextType: 'GENERAL',
    contextId: null,
    campusId: '11111111-1111-4111-8111-000000000001',
    effectiveCampusIds: ['11111111-1111-4111-8111-000000000001'],
    question: '东门地下通道暴雨积水怎么处置？',
    supplementFacts: { location: '东门地下通道' },
    retrievedAt: '2026-12-05T08:15:00Z',
    status,
    answerText: '按东校区预案执行警戒与抽排。',
    claims: [
      {
        claimNo: 1,
        statement: '按东校区预案执行警戒与抽排。',
        supported: true,
        evidenceStatus: status === 'CONFLICT' ? 'CONFLICTING' : 'SUPPORTED',
        citationIds: ['aaaaaaaa-aaaa-4aaa-8aaa-000000000001'],
      },
    ],
    citations: [
      {
        citationId: 'aaaaaaaa-aaaa-4aaa-8aaa-000000000001',
        claimNo: 1,
        chunkId: '88888888-8888-4888-8888-000000000001',
        clauseVersionId: CLAUSE_VER_ID,
        clauseId: '77777777-7777-4777-8777-000000000001',
        clauseKey: 'ART-2',
        versionId: '55555555-5555-4555-8555-000000000001',
        edition: '2026.1',
        sourceId: '44444444-4444-4444-8444-000000000001',
        sourceCode: 'FLOOD-EAST-PLAN',
        sourceTitle: '东校区暴雨防汛应急预案',
        publisher: '校园安全保卫处',
        locator: '第2章 > 第2条',
        clauseTitle: '第2条 东门地下通道积水警戒与抽排',
        quotedRange: '0..36',
        startOffset: 0,
        endOffset: 36,
        quotedText: '安排警戒封控与移动泵抽排两项协同任务。',
        score: 0.91,
        conflictSide: status === 'CONFLICT' ? 'SIDE_A' : null,
      },
    ],
    missingFacts: [],
    conflictSummary: status === 'CONFLICT' ? '两份有效条款冲突' : null,
    conflictGroups: [],
    resolutions: [],
    modelName: 'deterministic-grounded-qa-v1',
    promptVersion: 'qa-grounded-v1',
    usage: { promptTokens: 120, completionTokens: 48 },
    errorCode: status === 'FAILED' ? 'LLM_TIMEOUT' : null,
    errorMessage: status === 'FAILED' ? '模型响应超时' : null,
    createdAt: '2026-12-05T08:15:00Z',
  }
}

describe('mobile qa-model pure TS logic (S05)', () => {
  it('reassembles multi-byte Chinese UTF-8 SSE chunks split across ArrayBuffer boundaries', () => {
    const reducer = createQaStreamReducer()
    reducer.applyLocationHeader(`/api/v1/knowledge/answers/${ANSWER_ID}`)

    const wire
      = `event: delta\ndata: {"answerId":"${ANSWER_ID}","content":"暴雨预警颜色不能直接替代事件风险等级。"}\n\n`
        + `event: done\ndata: {"answerId":"${ANSWER_ID}","status":"ANSWERED","replayed":false,"usage":{"promptTokens":90,"completionTokens":35}}\n\n`
    const fullBytes = encodeUtf8(wire)

    // Feed 5 bytes at a time to intentionally split 3-byte Chinese UTF-8 sequences
    for (let i = 0; i < fullBytes.length; i += 5) {
      const slice = fullBytes.slice(i, Math.min(fullBytes.length, i + 5))
      reducer.pushChunk(slice.buffer)
    }
    reducer.flush()

    const snap = reducer.getSnapshot()
    expect(snap.answerId).toBe(ANSWER_ID)
    expect(snap.previewText).toBe('暴雨预警颜色不能直接替代事件风险等级。')
    expect(snap.terminalEvent).toBe('done')
    expect(snap.terminalStatus).toBe('ANSWERED')
    expect(snap.usage?.promptTokens).toBe(90)
    expect(snap.errorCode).toBeNull()
  })

  it('handles terminal error frame cleanly without done event', () => {
    const reducer = createQaStreamReducer()
    const wire = `event: error\ndata: {"answerId":"${ANSWER_ID}","code":"LLM_TIMEOUT","message":"模型生成响应超时"}\n\n`
    reducer.pushChunk(encodeUtf8(wire))
    reducer.flush()

    const snap = reducer.getSnapshot()
    expect(snap.answerId).toBe(ANSWER_ID)
    expect(snap.terminalEvent).toBe('error')
    expect(snap.terminalStatus).toBe('FAILED')
    expect(snap.errorCode).toBe('LLM_TIMEOUT')
    expect(snap.errorMessage).toBe('模型生成响应超时')
  })

  it('retains answerId for disconnect recovery when stream truncates mid-delta', () => {
    const reducer = createQaStreamReducer()
    reducer.applyLocationHeader(`/api/v1/knowledge/answers/${ANSWER_ID}`)
    const partial = encodeUtf8(`event: delta\ndata: {"answerId":"${ANSWER_ID}","content":"第一段"}\n\nevent: delta\ndata: {"answerId":"${ANSWER_ID}","content":"截断`)
    reducer.pushChunk(partial)

    const snap = reducer.getSnapshot()
    expect(snap.answerId).toBe(ANSWER_ID)
    expect(snap.previewText).toBe('第一段')
    expect(snap.terminalEvent).toBeNull()
  })

  it('parses contract-compliant QA answers and rejects malformed payloads', () => {
    const parsed = parseQaAnswerResponse(makeRawAnswer('CONFLICT'))
    expect(parsed.status).toBe('CONFLICT')
    expect(parsed.citations[0]?.conflictSide).toBe('SIDE_A')
    expect(parsed.citations[0]?.clauseVersionId).toBe(CLAUSE_VER_ID)

    expect(() => parseQaAnswerResponse({ answerId: 'only-id' })).toThrow()
    expect(extractAnswerIdFromLocation(`/api/v1/knowledge/answers/${ANSWER_ID}`)).toBe(ANSWER_ID)
    expect(findHeaderCaseInsensitive({ location: `/api/v1/knowledge/answers/${ANSWER_ID}` }, 'Location')).toBe(
      `/api/v1/knowledge/answers/${ANSWER_ID}`,
    )
    expect(buildQaClauseDetailUrl(CLAUSE_VER_ID, 'east-1')).toBe(
      `/pages/knowledge/clause?clauseVersionId=${CLAUSE_VER_ID}&campusId=east-1`,
    )
    expect(formatQaStatusMeta('NEEDS_CLARIFICATION').tagType).toBe('warning')
    expect(buildQaRequestBody({ question: '  测试问题  ', campusId: 'east-1' })).toEqual({
      question: '测试问题',
      contextType: 'GENERAL',
      topK: 6,
      campusId: 'east-1',
    })
  })
})
