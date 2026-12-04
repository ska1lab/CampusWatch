export type KnowledgeScopeType = 'ALL_CAMPUSES' | 'SPECIFIC_CAMPUSES'
export type KnowledgeVersionStatus = 'DRAFT' | 'ACTIVE' | 'WITHDRAWN'
export type KnowledgeIndexStatus = 'PENDING' | 'PARSING' | 'EMBEDDING' | 'READY' | 'FAILED'

export interface KnowledgeCampusRef {
  id: string
  code: string
  name: string
}

export interface KnowledgeVersionSummary {
  versionId: string
  edition: string
  fileId: string
  originalFilename: string
  status: KnowledgeVersionStatus
  indexStatus: KnowledgeIndexStatus
  failureStep: string | null
  scopeType: KnowledgeScopeType
  campuses: KnowledgeCampusRef[]
  validFrom: string
  validUntil: string | null
  clauseCount: number
  chunkCount: number
  version: number
  createdAt: string
}

export interface KnowledgeSourceItem {
  sourceId: string
  sourceCode: string
  title: string
  publisher: string
  publicOrigin: string
  summary: string | null
  createdBy: string
  createdAt: string
  updatedAt: string
  versions: KnowledgeVersionSummary[]
}

export interface KnowledgeSourceListResponse {
  page: number
  size: number
  total: number
  items: KnowledgeSourceItem[]
}

export interface KnowledgeSearchHit {
  chunkId: string
  clauseVersionId: string
  clauseId: string
  clauseKey: string
  versionId: string
  edition: string
  sourceId: string
  sourceCode: string
  sourceTitle: string
  publisher: string
  locator: string
  clauseTitle: string
  snippet: string
  startOffset: number
  endOffset: number
  score: number
  scopeType: KnowledgeScopeType
  campuses: KnowledgeCampusRef[]
  validFrom: string
  validUntil: string | null
  fileId: string
}

export interface KnowledgeSearchResponse {
  query: string
  asOf: string
  effectiveCampusIds: string[]
  total: number
  items: KnowledgeSearchHit[]
}

export interface AdjacentClauseRef {
  clauseVersionId: string
  clauseKey: string
  locator: string
  clauseTitle: string
}

export interface KnowledgeClauseDetail {
  clauseVersionId: string
  clauseId: string
  clauseKey: string
  materialRevision: number
  locator: string
  clauseTitle: string
  originalText: string
  validFrom: string
  validUntil: string | null
  withdrawnAt: string | null
  source: {
    sourceId: string
    sourceCode: string
    title: string
    publisher: string
    publicOrigin: string
  }
  version: {
    versionId: string
    edition: string
    status: KnowledgeVersionStatus
    indexStatus: KnowledgeIndexStatus
    scopeType: KnowledgeScopeType
    campuses: KnowledgeCampusRef[]
    validFrom: string
    validUntil: string | null
    supersedesVersionId: string | null
    fileId: string
    originalFilename: string
    mediaType: string
  }
  prevClause: AdjacentClauseRef | null
  nextClause: AdjacentClauseRef | null
  chunks: Array<{
    chunkId: string
    ordinal: number
    startOffset: number
    endOffset: number
  }>
}

export const QUICK_SEARCH_PRESETS: Array<{ label: string; query: string }> = [
  { label: '暴雨积水处置（R雨）', query: '东门地下通道暴雨积水警戒与抽排' },
  { label: '疑似火情初报（R火）', query: '教学楼疑似烟味无照片初报与零任务结案' },
]

const VALID_SCOPE_TYPES = new Set<KnowledgeScopeType>(['ALL_CAMPUSES', 'SPECIFIC_CAMPUSES'])
const VALID_VERSION_STATUSES = new Set<KnowledgeVersionStatus>(['DRAFT', 'ACTIVE', 'WITHDRAWN'])
const VALID_INDEX_STATUSES = new Set<KnowledgeIndexStatus>([
  'PENDING',
  'PARSING',
  'EMBEDDING',
  'READY',
  'FAILED',
])

function isRecord(value: unknown): value is Record<string, unknown> {
  return Boolean(value) && typeof value === 'object'
}

export function parseCampusRef(raw: unknown): KnowledgeCampusRef {
  if (!isRecord(raw)) {
    throw new Error('Invalid KnowledgeCampusRef payload')
  }
  if (typeof raw.id !== 'string' || typeof raw.code !== 'string' || typeof raw.name !== 'string') {
    throw new Error('KnowledgeCampusRef does not match knowledge contract')
  }
  return {
    id: raw.id,
    code: raw.code,
    name: raw.name,
  }
}

export function parseKnowledgeVersionSummary(raw: unknown): KnowledgeVersionSummary {
  if (!isRecord(raw)) {
    throw new Error('Invalid KnowledgeVersionSummary payload')
  }
  if (
    typeof raw.versionId !== 'string'
    || typeof raw.edition !== 'string'
    || typeof raw.fileId !== 'string'
    || typeof raw.originalFilename !== 'string'
    || typeof raw.status !== 'string'
    || !VALID_VERSION_STATUSES.has(raw.status as KnowledgeVersionStatus)
    || typeof raw.indexStatus !== 'string'
    || !VALID_INDEX_STATUSES.has(raw.indexStatus as KnowledgeIndexStatus)
    || typeof raw.scopeType !== 'string'
    || !VALID_SCOPE_TYPES.has(raw.scopeType as KnowledgeScopeType)
    || !Array.isArray(raw.campuses)
    || typeof raw.validFrom !== 'string'
    || typeof raw.clauseCount !== 'number'
    || typeof raw.chunkCount !== 'number'
    || typeof raw.version !== 'number'
    || typeof raw.createdAt !== 'string'
  ) {
    throw new Error('KnowledgeVersionSummary does not match /api/v1/knowledge/sources contract')
  }
  return {
    versionId: raw.versionId,
    edition: raw.edition,
    fileId: raw.fileId,
    originalFilename: raw.originalFilename,
    status: raw.status as KnowledgeVersionStatus,
    indexStatus: raw.indexStatus as KnowledgeIndexStatus,
    failureStep: typeof raw.failureStep === 'string' ? raw.failureStep : null,
    scopeType: raw.scopeType as KnowledgeScopeType,
    campuses: raw.campuses.map(parseCampusRef),
    validFrom: raw.validFrom,
    validUntil: typeof raw.validUntil === 'string' ? raw.validUntil : null,
    clauseCount: raw.clauseCount,
    chunkCount: raw.chunkCount,
    version: raw.version,
    createdAt: raw.createdAt,
  }
}

export function parseKnowledgeSourceListResponse(raw: unknown): KnowledgeSourceListResponse {
  if (!isRecord(raw)) {
    throw new Error('Invalid KnowledgeSourceListResponse payload')
  }
  if (
    typeof raw.page !== 'number'
    || typeof raw.size !== 'number'
    || typeof raw.total !== 'number'
    || !Array.isArray(raw.items)
  ) {
    throw new Error('KnowledgeSourceListResponse does not match /api/v1/knowledge/sources contract')
  }
  const items: KnowledgeSourceItem[] = raw.items.map((entry) => {
    if (!isRecord(entry)) {
      throw new Error('Invalid KnowledgeSourceItem payload')
    }
    if (
      typeof entry.sourceId !== 'string'
      || typeof entry.sourceCode !== 'string'
      || typeof entry.title !== 'string'
      || typeof entry.publisher !== 'string'
      || typeof entry.publicOrigin !== 'string'
      || typeof entry.createdBy !== 'string'
      || typeof entry.createdAt !== 'string'
      || typeof entry.updatedAt !== 'string'
      || !Array.isArray(entry.versions)
    ) {
      throw new Error('KnowledgeSourceItem does not match /api/v1/knowledge/sources contract')
    }
    return {
      sourceId: entry.sourceId,
      sourceCode: entry.sourceCode,
      title: entry.title,
      publisher: entry.publisher,
      publicOrigin: entry.publicOrigin,
      summary: typeof entry.summary === 'string' ? entry.summary : null,
      createdBy: entry.createdBy,
      createdAt: entry.createdAt,
      updatedAt: entry.updatedAt,
      versions: entry.versions.map(parseKnowledgeVersionSummary),
    }
  })
  return {
    page: raw.page,
    size: raw.size,
    total: raw.total,
    items,
  }
}

export function parseKnowledgeSearchResponse(raw: unknown): KnowledgeSearchResponse {
  if (!isRecord(raw)) {
    throw new Error('Invalid KnowledgeSearchResponse payload')
  }
  if (
    typeof raw.query !== 'string'
    || typeof raw.asOf !== 'string'
    || !Array.isArray(raw.effectiveCampusIds)
    || typeof raw.total !== 'number'
    || !Array.isArray(raw.items)
  ) {
    throw new Error('KnowledgeSearchResponse does not match /api/v1/knowledge/search contract')
  }
  const items: KnowledgeSearchHit[] = raw.items.map((entry) => {
    if (!isRecord(entry)) {
      throw new Error('Invalid KnowledgeSearchHit payload')
    }
    if (
      typeof entry.chunkId !== 'string'
      || typeof entry.clauseVersionId !== 'string'
      || typeof entry.clauseId !== 'string'
      || typeof entry.clauseKey !== 'string'
      || typeof entry.versionId !== 'string'
      || typeof entry.edition !== 'string'
      || typeof entry.sourceId !== 'string'
      || typeof entry.sourceCode !== 'string'
      || typeof entry.sourceTitle !== 'string'
      || typeof entry.publisher !== 'string'
      || typeof entry.locator !== 'string'
      || typeof entry.clauseTitle !== 'string'
      || typeof entry.snippet !== 'string'
      || typeof entry.startOffset !== 'number'
      || typeof entry.endOffset !== 'number'
      || typeof entry.score !== 'number'
      || typeof entry.scopeType !== 'string'
      || !VALID_SCOPE_TYPES.has(entry.scopeType as KnowledgeScopeType)
      || !Array.isArray(entry.campuses)
      || typeof entry.validFrom !== 'string'
      || typeof entry.fileId !== 'string'
    ) {
      throw new Error('KnowledgeSearchHit does not match /api/v1/knowledge/search contract')
    }
    return {
      chunkId: entry.chunkId,
      clauseVersionId: entry.clauseVersionId,
      clauseId: entry.clauseId,
      clauseKey: entry.clauseKey,
      versionId: entry.versionId,
      edition: entry.edition,
      sourceId: entry.sourceId,
      sourceCode: entry.sourceCode,
      sourceTitle: entry.sourceTitle,
      publisher: entry.publisher,
      locator: entry.locator,
      clauseTitle: entry.clauseTitle,
      snippet: entry.snippet,
      startOffset: entry.startOffset,
      endOffset: entry.endOffset,
      score: entry.score,
      scopeType: entry.scopeType as KnowledgeScopeType,
      campuses: entry.campuses.map(parseCampusRef),
      validFrom: entry.validFrom,
      validUntil: typeof entry.validUntil === 'string' ? entry.validUntil : null,
      fileId: entry.fileId,
    }
  })

  return {
    query: raw.query,
    asOf: raw.asOf,
    effectiveCampusIds: raw.effectiveCampusIds.filter((v): v is string => typeof v === 'string'),
    total: raw.total,
    items,
  }
}

function parseAdjacentClause(raw: unknown): AdjacentClauseRef | null {
  if (raw === null || raw === undefined) {
    return null
  }
  if (!isRecord(raw)) {
    throw new Error('Invalid AdjacentClauseRef payload')
  }
  if (
    typeof raw.clauseVersionId !== 'string'
    || typeof raw.clauseKey !== 'string'
    || typeof raw.locator !== 'string'
    || typeof raw.clauseTitle !== 'string'
  ) {
    throw new Error('AdjacentClauseRef does not match /api/v1/knowledge/clauses contract')
  }
  return {
    clauseVersionId: raw.clauseVersionId,
    clauseKey: raw.clauseKey,
    locator: raw.locator,
    clauseTitle: raw.clauseTitle,
  }
}

export function parseKnowledgeClauseDetail(raw: unknown): KnowledgeClauseDetail {
  if (!isRecord(raw) || !isRecord(raw.source) || !isRecord(raw.version)) {
    throw new Error('Invalid KnowledgeClauseDetail payload')
  }
  const source = raw.source
  const version = raw.version
  if (
    typeof raw.clauseVersionId !== 'string'
    || typeof raw.clauseId !== 'string'
    || typeof raw.clauseKey !== 'string'
    || typeof raw.materialRevision !== 'number'
    || typeof raw.locator !== 'string'
    || typeof raw.clauseTitle !== 'string'
    || typeof raw.originalText !== 'string'
    || typeof raw.validFrom !== 'string'
    || typeof source.sourceId !== 'string'
    || typeof source.sourceCode !== 'string'
    || typeof source.title !== 'string'
    || typeof source.publisher !== 'string'
    || typeof source.publicOrigin !== 'string'
    || typeof version.versionId !== 'string'
    || typeof version.edition !== 'string'
    || typeof version.status !== 'string'
    || !VALID_VERSION_STATUSES.has(version.status as KnowledgeVersionStatus)
    || typeof version.indexStatus !== 'string'
    || !VALID_INDEX_STATUSES.has(version.indexStatus as KnowledgeIndexStatus)
    || typeof version.scopeType !== 'string'
    || !VALID_SCOPE_TYPES.has(version.scopeType as KnowledgeScopeType)
    || !Array.isArray(version.campuses)
    || typeof version.validFrom !== 'string'
    || typeof version.fileId !== 'string'
    || typeof version.originalFilename !== 'string'
    || typeof version.mediaType !== 'string'
    || !Array.isArray(raw.chunks)
  ) {
    throw new Error('KnowledgeClauseDetail does not match /api/v1/knowledge/clauses contract')
  }

  return {
    clauseVersionId: raw.clauseVersionId,
    clauseId: raw.clauseId,
    clauseKey: raw.clauseKey,
    materialRevision: raw.materialRevision,
    locator: raw.locator,
    clauseTitle: raw.clauseTitle,
    originalText: raw.originalText,
    validFrom: raw.validFrom,
    validUntil: typeof raw.validUntil === 'string' ? raw.validUntil : null,
    withdrawnAt: typeof raw.withdrawnAt === 'string' ? raw.withdrawnAt : null,
    source: {
      sourceId: source.sourceId,
      sourceCode: source.sourceCode,
      title: source.title,
      publisher: source.publisher,
      publicOrigin: source.publicOrigin,
    },
    version: {
      versionId: version.versionId,
      edition: version.edition,
      status: version.status as KnowledgeVersionStatus,
      indexStatus: version.indexStatus as KnowledgeIndexStatus,
      scopeType: version.scopeType as KnowledgeScopeType,
      campuses: version.campuses.map(parseCampusRef),
      validFrom: version.validFrom,
      validUntil: typeof version.validUntil === 'string' ? version.validUntil : null,
      supersedesVersionId:
        typeof version.supersedesVersionId === 'string' ? version.supersedesVersionId : null,
      fileId: version.fileId,
      originalFilename: version.originalFilename,
      mediaType: version.mediaType,
    },
    prevClause: parseAdjacentClause(raw.prevClause),
    nextClause: parseAdjacentClause(raw.nextClause),
    chunks: raw.chunks.map((ck) => {
      if (!isRecord(ck)) {
        throw new Error('Invalid ChunkRef payload')
      }
      if (
        typeof ck.chunkId !== 'string'
        || typeof ck.ordinal !== 'number'
        || typeof ck.startOffset !== 'number'
        || typeof ck.endOffset !== 'number'
      ) {
        throw new Error('ChunkRef does not match /api/v1/knowledge/clauses contract')
      }
      return {
        chunkId: ck.chunkId,
        ordinal: ck.ordinal,
        startOffset: ck.startOffset,
        endOffset: ck.endOffset,
      }
    }),
  }
}

export function formatScopeBadge(
  scopeType: KnowledgeScopeType,
  campuses: KnowledgeCampusRef[],
): string {
  if (scopeType === 'ALL_CAMPUSES') {
    return '全校通用'
  }
  if (campuses.length === 0) {
    return '限定校区'
  }
  return campuses.map(c => c.name).join('、')
}

export function isClauseApplicableToCampus(
  scopeType: KnowledgeScopeType,
  campuses: KnowledgeCampusRef[],
  campusId?: string | null,
): boolean {
  if (scopeType === 'ALL_CAMPUSES') {
    return true
  }
  if (!campusId) {
    return false
  }
  return campuses.some(c => c.id === campusId)
}

export function formatScorePercent(score: number): string {
  if (!Number.isFinite(score)) {
    return '0%'
  }
  const clamped = Math.max(0, Math.min(1, score))
  return `${Math.round(clamped * 100)}%`
}
