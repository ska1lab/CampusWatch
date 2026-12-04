import { describe, expect, it, vi } from 'vitest'
import {
  SseParseError,
  createPureTsUtf8Decoder,
  createSseFrameParser,
  parseSseByteChunks,
  type SseEvent,
} from '@/api/sse-parser'
import { streamSsePost } from '@/api/sse'

function createMulberry32(seed: number): () => number {
  let state = seed >>> 0
  return () => {
    state = (state + 0x6d2b79f5) >>> 0
    let t = Math.imul(state ^ (state >>> 15), 1 | state)
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296
  }
}

function splitBytesRandomly(bytes: Uint8Array, seed: number): Uint8Array[] {
  const rand = createMulberry32(seed)
  const chunks: Uint8Array[] = []
  let offset = 0
  while (offset < bytes.length) {
    const remaining = bytes.length - offset
    const maxStep = Math.min(remaining, 7)
    const step = Math.floor(rand() * (maxStep + 1)) // includes 0-byte chunk case
    if (step === 0) {
      chunks.push(new Uint8Array(0))
      if (rand() < 0.7) {
        const forced = Math.min(remaining, Math.max(1, Math.ceil(rand() * maxStep)))
        chunks.push(bytes.slice(offset, offset + forced))
        offset += forced
      }
      continue
    }
    chunks.push(bytes.slice(offset, offset + step))
    offset += step
  }
  return chunks
}

describe('sse-parser', () => {
  const encoder = new TextEncoder()

  const sampleStream = [
    ': keepalive comment',
    '',
    'event: delta',
    'data: {"content":"暴雨积水预警：东门路段出现积水🌊，"}',
    '',
    'event: delta',
    'data: {"content":"请师生绕行并核对《防汛应急预案》第3条。"}',
    '',
    'event: done',
    'data: {"usage":{"promptTokens":42,"completionTokens":28},"answerId":"ans-001"}',
    '',
    'event: error',
    'data: {"code":"LLM_TIMEOUT","message":"模型响应超时，请稍后重试"}',
    '',
  ].join('\n')

  const expectedEvents: SseEvent[] = [
    {
      event: 'delta',
      data: { content: '暴雨积水预警：东门路段出现积水🌊，' },
      rawData: '{"content":"暴雨积水预警：东门路段出现积水🌊，"}',
    },
    {
      event: 'delta',
      data: { content: '请师生绕行并核对《防汛应急预案》第3条。' },
      rawData: '{"content":"请师生绕行并核对《防汛应急预案》第3条。"}',
    },
    {
      event: 'done',
      data: { usage: { promptTokens: 42, completionTokens: 28 }, answerId: 'ans-001' },
      rawData: '{"usage":{"promptTokens":42,"completionTokens":28},"answerId":"ans-001"}',
    },
    {
      event: 'error',
      data: { code: 'LLM_TIMEOUT', message: '模型响应超时，请稍后重试' },
      rawData: '{"code":"LLM_TIMEOUT","message":"模型响应超时，请稍后重试"}',
    },
  ]

  it('parses unsplit stream into delta/done/error events', () => {
    const fullBytes = encoder.encode(sampleStream)
    expect(parseSseByteChunks([fullBytes])).toEqual(expectedEvents)
  })

  it('matches full-stream events across 100 seeded random byte-boundary splits (with UTF-8 Chinese & CRLF)', () => {
    const crlfVariant = sampleStream.replace(/\n/g, '\r\n')
    const streams = [encoder.encode(sampleStream), encoder.encode(crlfVariant)]

    for (let i = 0; i < 100; i++) {
      const seed = 20261204 + i
      const bytes = streams[i % streams.length]!
      const chunks = splitBytesRandomly(bytes, seed)
      const parsed = parseSseByteChunks(chunks)
      expect(parsed, `mismatch at seed=${seed}`).toEqual(expectedEvents)
    }
  })

  it('matches full-stream events using pure-TS UTF-8 decoder fallback across 100 random splits', () => {
    const bytes = encoder.encode(sampleStream)
    for (let i = 0; i < 100; i++) {
      const seed = 99000 + i
      const chunks = splitBytesRandomly(bytes, seed)
      const parsed = parseSseByteChunks(chunks, { decoder: createPureTsUtf8Decoder() })
      expect(parsed, `pure-TS decoder mismatch at seed=${seed}`).toEqual(expectedEvents)
    }
  })

  it('throws SseParseError on malformed JSON payload and supports reset()', () => {
    const parser = createSseFrameParser()
    expect(() => parser.pushText('event: delta\ndata: {not-json}\n\n')).toThrow(SseParseError)
    parser.reset()
    expect(parser.pushText('event: delta\ndata: {"content":"恢复"}\n\n')).toEqual([
      { event: 'delta', data: { content: '恢复' }, rawData: '{"content":"恢复"}' },
    ])
  })

  it('streams POST response with Bearer token via streamSsePost', async () => {
    const bytes = encoder.encode(sampleStream)
    const chunks = splitBytesRandomly(bytes, 777)
    const body = new ReadableStream<Uint8Array>({
      start(controller) {
        for (const chunk of chunks) {
          controller.enqueue(chunk)
        }
        controller.close()
      },
    })

    const mockFetch = vi.fn<typeof fetch>().mockResolvedValue(
      new Response(body, {
        status: 200,
        headers: { 'Content-Type': 'text/event-stream; charset=utf-8' },
      }),
    )

    const streamed: SseEvent[] = []
    const all = await streamSsePost({
      path: '/api/v1/knowledge/answers',
      baseUrl: 'http://localhost:8080',
      token: 'opaque-token',
      body: { question: '东门积水怎么处理？' },
      fetchImpl: mockFetch,
      onEvent: (ev) => streamed.push(ev),
    })

    expect(mockFetch).toHaveBeenCalledWith(
      'http://localhost:8080/api/v1/knowledge/answers',
      expect.objectContaining({
        method: 'POST',
        headers: expect.objectContaining({
          Accept: 'text/event-stream',
          Authorization: 'Bearer opaque-token',
        }),
      }),
    )
    expect(all).toEqual(expectedEvents)
    expect(streamed).toEqual(expectedEvents)
  })
})
