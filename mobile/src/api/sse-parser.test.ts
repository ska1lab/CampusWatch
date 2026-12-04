import { describe, expect, it } from 'vitest'
import {
  createPureTsUtf8Decoder,
  createSseFrameParser,
  parseSseByteChunks,

  SseParseError,
} from './sse-parser'
import type { SseEvent } from './sse-parser'

function createMulberry32(seed: number): () => number {
  let state = seed >>> 0
  return () => {
    state = (state + 0x6D2B79F5) >>> 0
    let t = Math.imul(state ^ (state >>> 15), 1 | state)
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296
  }
}

function splitBytesRandomly(bytes: Uint8Array, seed: number): ArrayBuffer[] {
  const rand = createMulberry32(seed)
  const chunks: ArrayBuffer[] = []
  let offset = 0
  while (offset < bytes.length) {
    const remaining = bytes.length - offset
    const maxStep = Math.min(remaining, 7)
    const step = Math.floor(rand() * (maxStep + 1))
    if (step === 0) {
      chunks.push(new ArrayBuffer(0))
      if (rand() < 0.7) {
        const forced = Math.min(remaining, Math.max(1, Math.ceil(rand() * maxStep)))
        chunks.push(bytes.slice(offset, offset + forced).buffer)
        offset += forced
      }
      continue
    }
    chunks.push(bytes.slice(offset, offset + step).buffer)
    offset += step
  }
  return chunks
}

describe('mobile sse-parser (pure TS, no uni.*)', () => {
  const encoder = new TextEncoder()

  const sampleStream = [
    ': keepalive',
    '',
    'event: delta',
    'data: {"content":"教学楼疑似火情🔥：暂未发现明火，"}',
    '',
    'event: delta',
    'data: {"content":"请先确认校区位置与现场描述。"}',
    '',
    'event: done',
    'data: {"usage":{"promptTokens":18,"completionTokens":24}}',
    '',
    'event: error',
    'data: {"code":"LLM_TIMEOUT","message":"模型响应超时"}',
    '',
  ].join('\n')

  const expectedEvents: SseEvent[] = [
    {
      event: 'delta',
      data: { content: '教学楼疑似火情🔥：暂未发现明火，' },
      rawData: '{"content":"教学楼疑似火情🔥：暂未发现明火，"}',
    },
    {
      event: 'delta',
      data: { content: '请先确认校区位置与现场描述。' },
      rawData: '{"content":"请先确认校区位置与现场描述。"}',
    },
    {
      event: 'done',
      data: { usage: { promptTokens: 18, completionTokens: 24 } },
      rawData: '{"usage":{"promptTokens":18,"completionTokens":24}}',
    },
    {
      event: 'error',
      data: { code: 'LLM_TIMEOUT', message: '模型响应超时' },
      rawData: '{"code":"LLM_TIMEOUT","message":"模型响应超时"}',
    },
  ]

  it('matches full-stream events across 100 seeded random ArrayBuffer splits (UTF-8 Chinese & CRLF)', () => {
    const crlfBytes = encoder.encode(sampleStream.replace(/\n/g, '\r\n'))
    const utf8Bytes = encoder.encode(sampleStream)

    for (let i = 0; i < 100; i++) {
      const seed = 30261204 + i
      const bytes = i % 2 === 0 ? utf8Bytes : crlfBytes
      const chunks = splitBytesRandomly(bytes, seed)
      const parsed = parseSseByteChunks(chunks)
      expect(parsed, `mismatch at seed=${seed}`).toEqual(expectedEvents)
    }
  })

  it('matches full-stream events using pure-TS UTF-8 decoder across 100 random ArrayBuffer splits', () => {
    const bytes = encoder.encode(sampleStream)
    for (let i = 0; i < 100; i++) {
      const seed = 88000 + i
      const chunks = splitBytesRandomly(bytes, seed)
      const parsed = parseSseByteChunks(chunks, { decoder: createPureTsUtf8Decoder() })
      expect(parsed, `pure-TS decoder mismatch at seed=${seed}`).toEqual(expectedEvents)
    }
  })

  it('throws SseParseError on invalid JSON and supports reset', () => {
    const parser = createSseFrameParser()
    expect(() => parser.pushText('event: error\ndata: invalid\n\n')).toThrow(SseParseError)
    parser.reset()
    expect(parser.pushText('event: delta\ndata: {"content":"正常"}\n\n')).toEqual([
      { event: 'delta', data: { content: '正常' }, rawData: '{"content":"正常"}' },
    ])
  })
})
