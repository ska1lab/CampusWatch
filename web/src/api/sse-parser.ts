export type SseKnownEventName = 'delta' | 'done' | 'error'

export interface SseDeltaData {
  content: string
  [key: string]: unknown
}

export interface SseUsage {
  promptTokens?: number
  completionTokens?: number
  [key: string]: unknown
}

export interface SseDoneData {
  usage?: SseUsage
  [key: string]: unknown
}

export interface SseErrorData {
  code: string
  message: string
  [key: string]: unknown
}

export type SseEvent =
  | { event: 'delta'; data: SseDeltaData; rawData: string; id?: string }
  | { event: 'done'; data: SseDoneData; rawData: string; id?: string }
  | { event: 'error'; data: SseErrorData; rawData: string; id?: string }
  | { event: string; data: unknown; rawData: string; id?: string }

export class SseParseError extends Error {
  readonly rawData: string

  constructor(message: string, rawData: string, cause?: unknown) {
    super(message)
    this.name = 'SseParseError'
    this.rawData = rawData
    if (cause !== undefined) {
      ;(this as Error & { cause?: unknown }).cause = cause
    }
  }
}

export interface Utf8StreamDecoder {
  decode(chunk: Uint8Array): string
  flush(): string
  reset(): void
}

/**
 * Pure TypeScript incremental UTF-8 decoder for environments without global TextDecoder
 * (e.g., older mini-program JS runtimes) and deterministic fallback testing.
 */
export function createPureTsUtf8Decoder(): Utf8StreamDecoder {
  let pending: number[] = []
  let expectedBytes = 0

  function decodeBytes(bytes: Uint8Array, flushTrailing: boolean): string {
    let out = ''
    for (let i = 0; i < bytes.length; i++) {
      const b = bytes[i]!
      if (expectedBytes === 0) {
        if (b <= 0x7f) {
          out += String.fromCharCode(b)
        } else if (b >= 0xc2 && b <= 0xdf) {
          pending = [b]
          expectedBytes = 2
        } else if (b >= 0xe0 && b <= 0xef) {
          pending = [b]
          expectedBytes = 3
        } else if (b >= 0xf0 && b <= 0xf4) {
          pending = [b]
          expectedBytes = 4
        } else {
          out += '\ufffd'
        }
        continue
      }

      if (b < 0x80 || b > 0xbf) {
        out += '\ufffd'
        pending = []
        expectedBytes = 0
        i -= 1
        continue
      }

      pending.push(b)
      if (pending.length < expectedBytes) {
        continue
      }

      const codePoint = decodeSequence(pending)
      pending = []
      expectedBytes = 0
      if (codePoint === null) {
        out += '\ufffd'
      } else {
        out += String.fromCodePoint(codePoint)
      }
    }

    if (flushTrailing && pending.length > 0) {
      out += '\ufffd'
      pending = []
      expectedBytes = 0
    }
    return out
  }

  return {
    decode(chunk: Uint8Array): string {
      return decodeBytes(chunk, false)
    },
    flush(): string {
      return decodeBytes(new Uint8Array(0), true)
    },
    reset(): void {
      pending = []
      expectedBytes = 0
    },
  }
}

function decodeSequence(seq: number[]): number | null {
  if (seq.length === 2) {
    return ((seq[0]! & 0x1f) << 6) | (seq[1]! & 0x3f)
  }
  if (seq.length === 3) {
    const cp = ((seq[0]! & 0x0f) << 12) | ((seq[1]! & 0x3f) << 6) | (seq[2]! & 0x3f)
    if (cp < 0x800 || (cp >= 0xd800 && cp <= 0xdfff)) {
      return null
    }
    return cp
  }
  if (seq.length === 4) {
    const cp =
      ((seq[0]! & 0x07) << 18) |
      ((seq[1]! & 0x3f) << 12) |
      ((seq[2]! & 0x3f) << 6) |
      (seq[3]! & 0x3f)
    if (cp < 0x10000 || cp > 0x10ffff) {
      return null
    }
    return cp
  }
  return null
}

function createDefaultUtf8Decoder(): Utf8StreamDecoder {
  if (typeof TextDecoder !== 'undefined') {
    let decoder = new TextDecoder('utf-8')
    return {
      decode(chunk: Uint8Array): string {
        return decoder.decode(chunk, { stream: true })
      },
      flush(): string {
        return decoder.decode()
      },
      reset(): void {
        decoder = new TextDecoder('utf-8')
      },
    }
  }
  return createPureTsUtf8Decoder()
}

export interface SseFrameParserOptions {
  decoder?: Utf8StreamDecoder
}

export interface SseFrameParser {
  pushBytes(chunk: Uint8Array | ArrayBuffer): SseEvent[]
  pushText(chunk: string): SseEvent[]
  flush(): SseEvent[]
  reset(): void
}

function toUint8Array(chunk: Uint8Array | ArrayBuffer): Uint8Array {
  return chunk instanceof Uint8Array ? chunk : new Uint8Array(chunk)
}

function parseFrameBlock(block: string): SseEvent | null {
  if (!block.trim()) {
    return null
  }
  let eventName = 'message'
  let eventId: string | undefined
  const dataLines: string[] = []

  const lines = block.split('\n')
  for (const line of lines) {
    if (line === '' || line.startsWith(':')) {
      continue
    }
    const colonIndex = line.indexOf(':')
    const field = colonIndex === -1 ? line : line.slice(0, colonIndex)
    let value = colonIndex === -1 ? '' : line.slice(colonIndex + 1)
    if (value.startsWith(' ')) {
      value = value.slice(1)
    }

    if (field === 'event') {
      eventName = value || 'message'
    } else if (field === 'data') {
      dataLines.push(value)
    } else if (field === 'id') {
      eventId = value
    }
  }

  if (dataLines.length === 0) {
    return null
  }

  const rawData = dataLines.join('\n')
  let parsedData: unknown
  try {
    parsedData = JSON.parse(rawData)
  } catch (err) {
    throw new SseParseError(`Invalid JSON payload in SSE "${eventName}" frame`, rawData, err)
  }

  return buildTypedEvent(eventName, parsedData, rawData, eventId)
}

function buildTypedEvent(
  eventName: string,
  parsedData: unknown,
  rawData: string,
  id?: string,
): SseEvent {
  const base = id !== undefined ? { rawData, id } : { rawData }
  if (eventName === 'delta') {
    if (
      !parsedData ||
      typeof parsedData !== 'object' ||
      typeof (parsedData as Record<string, unknown>).content !== 'string'
    ) {
      throw new SseParseError('SSE "delta" frame requires string "content" field', rawData)
    }
    return { event: 'delta', data: parsedData as SseDeltaData, ...base }
  }
  if (eventName === 'done') {
    if (!parsedData || typeof parsedData !== 'object') {
      throw new SseParseError('SSE "done" frame requires JSON object payload', rawData)
    }
    return { event: 'done', data: parsedData as SseDoneData, ...base }
  }
  if (eventName === 'error') {
    const record = parsedData as Record<string, unknown> | null
    if (
      !record ||
      typeof record !== 'object' ||
      typeof record.code !== 'string' ||
      typeof record.message !== 'string'
    ) {
      throw new SseParseError(
        'SSE "error" frame requires string "code" and "message" fields',
        rawData,
      )
    }
    return { event: 'error', data: parsedData as SseErrorData, ...base }
  }
  return { event: eventName, data: parsedData, ...base }
}

/**
 * Creates a stateful, zero-platform-dependency SSE frame parser compliant with
 * CampusWatch's cross-end chunked protocol (POST + text/event-stream, \n\n frame delimiter).
 */
export function createSseFrameParser(options?: SseFrameParserOptions): SseFrameParser {
  const decoder = options?.decoder ?? createDefaultUtf8Decoder()
  let textBuffer = ''
  let pendingCarriageReturn = false

  function appendNormalized(rawText: string): void {
    let text = rawText
    if (pendingCarriageReturn) {
      pendingCarriageReturn = false
      if (text.startsWith('\n')) {
        text = text.slice(1)
      }
      textBuffer += '\n'
    }
    if (text.endsWith('\r')) {
      pendingCarriageReturn = true
      text = text.slice(0, -1)
    }
    textBuffer += text.replace(/\r\n/g, '\n').replace(/\r/g, '\n')
  }

  function drainCompleteFrames(): SseEvent[] {
    const events: SseEvent[] = []
    let delimiterIndex = textBuffer.indexOf('\n\n')
    while (delimiterIndex !== -1) {
      const block = textBuffer.slice(0, delimiterIndex)
      textBuffer = textBuffer.slice(delimiterIndex + 2)
      const parsed = parseFrameBlock(block)
      if (parsed) {
        events.push(parsed)
      }
      delimiterIndex = textBuffer.indexOf('\n\n')
    }
    return events
  }

  return {
    pushBytes(chunk: Uint8Array | ArrayBuffer): SseEvent[] {
      const bytes = toUint8Array(chunk)
      if (bytes.byteLength === 0) {
        return []
      }
      const decoded = decoder.decode(bytes)
      if (!decoded) {
        return []
      }
      appendNormalized(decoded)
      return drainCompleteFrames()
    },

    pushText(chunk: string): SseEvent[] {
      if (!chunk) {
        return []
      }
      appendNormalized(chunk)
      return drainCompleteFrames()
    },

    flush(): SseEvent[] {
      const trailingDecoded = decoder.flush()
      if (trailingDecoded) {
        appendNormalized(trailingDecoded)
      }
      if (pendingCarriageReturn) {
        pendingCarriageReturn = false
        textBuffer += '\n'
      }
      const events = drainCompleteFrames()
      if (textBuffer.trim()) {
        const trailingEvent = parseFrameBlock(textBuffer)
        if (trailingEvent) {
          events.push(trailingEvent)
        }
      }
      textBuffer = ''
      return events
    },

    reset(): void {
      decoder.reset()
      textBuffer = ''
      pendingCarriageReturn = false
    },
  }
}

export function parseSseByteChunks(
  chunks: ReadonlyArray<Uint8Array | ArrayBuffer>,
  options?: SseFrameParserOptions,
): SseEvent[] {
  const parser = createSseFrameParser(options)
  const events: SseEvent[] = []
  for (const chunk of chunks) {
    events.push(...parser.pushBytes(chunk))
  }
  events.push(...parser.flush())
  return events
}
