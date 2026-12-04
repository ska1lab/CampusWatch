import { http } from '@/api/http'

export type FilePurpose =
  | 'KNOWLEDGE_SOURCE'
  | 'REPORT_ATTACHMENT'
  | 'FEEDBACK_ATTACHMENT'
  | 'VERIFICATION_EVIDENCE'

export type KnowledgeScopeType = 'ALL_CAMPUSES' | 'SPECIFIC_CAMPUSES'
export type KnowledgeVersionStatus = 'DRAFT' | 'ACTIVE' | 'WITHDRAWN'
export type KnowledgeIndexStatus = 'PENDING' | 'PARSING' | 'EMBEDDING' | 'READY' | 'FAILED'
export type KnowledgeReviewDecision = 'APPROVE' | 'WITHDRAW'

export interface FileAssetResponse {
  fileId: string
  uploaderId: string
  purpose: FilePurpose
  originalFilename: string
  mediaType: string
  size: number
  digest: string
  validationStatus: string
  createdAt: string
}

export interface CampusRef {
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
  campuses: CampusRef[]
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

export interface CreateKnowledgeSourceRequest {
  sourceCode: string
  title: string
  publisher: string
  publicOrigin: string
  summary?: string
}

export interface CreateKnowledgeVersionRequest {
  edition: string
  fileId: string
  scopeType: KnowledgeScopeType
  campusIds?: string[]
  validFrom?: string
  validUntil?: string | null
  changeSummary?: string
}

export interface ReviewKnowledgeVersionRequest {
  decision: KnowledgeReviewDecision
  expectedVersion: number
  reason: string
  validFrom?: string
  validUntil?: string | null
  supersedesVersionId?: string | null
  materialChangedClauseKeys?: string[]
}

export interface KnowledgeClauseItem {
  clauseVersionId: string
  clauseId: string
  clauseKey: string
  locator: string
  clauseTitle: string
  originalText: string
  materialRevision: number
  chunkCount: number
  validFrom: string
  validUntil: string | null
  withdrawnAt: string | null
}

export interface KnowledgeVersionDetailResponse {
  versionId: string
  sourceId: string
  sourceCode: string
  sourceTitle: string
  publisher: string
  publicOrigin: string
  edition: string
  fileId: string
  originalFilename: string
  mediaType: string
  digest: string
  status: KnowledgeVersionStatus
  indexStatus: KnowledgeIndexStatus
  failureStep: string | null
  failureMessage: string | null
  indexAttemptCount: number
  scopeType: KnowledgeScopeType
  campuses: CampusRef[]
  validFrom: string
  validUntil: string | null
  changeSummary: string | null
  supersedesVersionId: string | null
  reviewedBy: string | null
  reviewedAt: string | null
  reviewReason: string | null
  version: number
  clauseCount: number
  chunkCount: number
  createdBy: string
  createdAt: string
  updatedAt: string
  clauses: KnowledgeClauseItem[]
}

export interface KnowledgeSearchRequest {
  query: string
  campusId?: string | null
  sourceId?: string | null
  topK?: number
  asOf?: string | null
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
  campuses: CampusRef[]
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

export interface KnowledgeClauseDetailResponse {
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
    campuses: CampusRef[]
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

export interface PublicPreplanTemplate {
  key: 'FLOOD' | 'FIRE'
  label: string
  sourceCode: string
  title: string
  publisher: string
  publicOrigin: string
  summary: string
  edition: string
  filename: string
  scopeType: KnowledgeScopeType
  markdownContent: string
}

export const PUBLIC_PREPLAN_TEMPLATES: PublicPreplanTemplate[] = [
  {
    key: 'FLOOD',
    label: '公开防汛应急预案示例（R雨）',
    sourceCode: 'FLOOD-EAST-PLAN',
    title: '东校区暴雨防汛应急预案',
    publisher: '校园安全保卫处',
    publicOrigin: '校务公开栏 · 2026 年公开防汛预案',
    summary: '明确东校区暴雨积水预警与事件定级分离、东门地下通道警戒抽排与同地归并规则。',
    edition: '2026.1',
    filename: 'east-campus-flood-plan-2026.md',
    scopeType: 'SPECIFIC_CAMPUSES',
    markdownContent: `# 第1章 预警与定级原则

## 第1条 预警颜色与事件定级分离
气象部门或校内发布的暴雨黄色、橙色预警颜色仅用于前期风险提示与定向通知，不能直接替代校园安全事件的风险等级。值班管理员须结合现场积水深度、受影响教学与通行范围核实后人工定级。

# 第2章 东门低洼区域现场处置

## 第2条 东门地下通道积水警戒与抽排
当东门地下通道或周边低洼路段出现明显积水并影响通行时，值班管理员定级后应至少安排两项必办协同任务：一是在积水两端设置警戒线与绕行北门引导标识；二是调派移动抽水泵清理排水口并持续抽排至恢复安全通行。

## 第3条 多人同地积水上报归并
同一暴雨时段内多名师生报告东校区同一处积水点的，值班管理员应将其归入同一受理事件统一组织处置，并保留各自原始上报记录与个人进度摘要。
`,
  },
  {
    key: 'FIRE',
    label: '公开教学楼消防预案示例（R火）',
    sourceCode: 'FIRE-CAMPUS-PLAN',
    title: '校园教学楼消防安全与疑似火情核实预案',
    publisher: '校园消防安全委员会',
    publicOrigin: '校务公开栏 · 2026 年公开消防制度',
    summary: '规范教学楼疑似火情无照片初报受理、现场疏散扑救及核实排除后零任务结案口径。',
    edition: '2026.1',
    filename: 'campus-fire-safety-plan-2026.md',
    scopeType: 'ALL_CAMPUSES',
    markdownContent: `# 第1章 疑似火情初报与信息核实

## 第1条 无照片初报与先核实原则
师生在教学楼发现疑似烟味、异响或火情隐患时，即使未拍摄现场照片，只要提供明确校区、楼宇位置与现象描述即可受理。对缺少楼层、房间号或烟雾来源等关键事实时，应先针对影响判断的缺失事实追问核实。

## 第2条 教学楼疏散与初期灭火处置
确认教学楼发生明火或持续浓烟时，应立即触发楼层疏散引导、切断非消防电源并通知微型消防站到场扑救，同时上报值班管理员定级。

## 第3条 核实排除后的零任务结案口径
经现场人工核实确认为设备蒸汽、误报或其他非火情因素且无后续隐患的，管理员须留存核实材料、明确结论与无需派发协同任务的理由，经人工确认后可零任务结案。
`,
  },
]

export function generateKnowledgeIdempotencyKey(prefix: string): string {
  const randomPart =
    typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function'
      ? crypto.randomUUID()
      : `${Date.now()}-${Math.random().toString(16).slice(2, 10)}`
  return `${prefix}-${randomPart}`.slice(0, 128)
}

export async function uploadControlledFile(
  file: File,
  purpose: FilePurpose,
  idempotencyKey?: string,
): Promise<FileAssetResponse> {
  const formData = new FormData()
  formData.append('file', file, file.name)
  formData.append('purpose', purpose)
  const headers: Record<string, string> = {}
  if (idempotencyKey?.trim()) {
    headers['Idempotency-Key'] = idempotencyKey.trim()
  }
  const { data } = await http.post<FileAssetResponse>('/api/v1/files', formData, { headers })
  return data
}

export async function downloadControlledFile(fileId: string): Promise<Blob> {
  const { data } = await http.get<Blob>(`/api/v1/files/${encodeURIComponent(fileId)}`, {
    responseType: 'blob',
  })
  return data
}

export async function fetchKnowledgeSources(params?: {
  campusId?: string
  keyword?: string
  page?: number
  size?: number
}): Promise<KnowledgeSourceListResponse> {
  const { data } = await http.get<KnowledgeSourceListResponse>('/api/v1/knowledge/sources', {
    params,
  })
  return data
}

export async function createKnowledgeSource(
  payload: CreateKnowledgeSourceRequest,
  idempotencyKey?: string,
): Promise<KnowledgeSourceItem> {
  const headers: Record<string, string> = {}
  if (idempotencyKey?.trim()) {
    headers['Idempotency-Key'] = idempotencyKey.trim()
  }
  const { data } = await http.post<KnowledgeSourceItem>('/api/v1/knowledge/sources', payload, {
    headers,
  })
  return data
}

export async function createKnowledgeVersion(
  sourceId: string,
  payload: CreateKnowledgeVersionRequest,
  idempotencyKey?: string,
): Promise<KnowledgeVersionDetailResponse> {
  const headers: Record<string, string> = {}
  if (idempotencyKey?.trim()) {
    headers['Idempotency-Key'] = idempotencyKey.trim()
  }
  const { data } = await http.post<KnowledgeVersionDetailResponse>(
    `/api/v1/knowledge/sources/${encodeURIComponent(sourceId)}/versions`,
    payload,
    { headers },
  )
  return data
}

export async function fetchKnowledgeVersionDetail(
  versionId: string,
): Promise<KnowledgeVersionDetailResponse> {
  const { data } = await http.get<KnowledgeVersionDetailResponse>(
    `/api/v1/knowledge/versions/${encodeURIComponent(versionId)}`,
  )
  return data
}

export async function reviewKnowledgeVersion(
  versionId: string,
  payload: ReviewKnowledgeVersionRequest,
  idempotencyKey?: string,
): Promise<KnowledgeVersionDetailResponse> {
  const headers: Record<string, string> = {}
  if (idempotencyKey?.trim()) {
    headers['Idempotency-Key'] = idempotencyKey.trim()
  }
  const { data } = await http.post<KnowledgeVersionDetailResponse>(
    `/api/v1/knowledge/versions/${encodeURIComponent(versionId)}/reviews`,
    payload,
    { headers },
  )
  return data
}

export async function retryKnowledgeVersionIndex(
  versionId: string,
  idempotencyKey?: string,
): Promise<KnowledgeVersionDetailResponse> {
  const headers: Record<string, string> = {}
  if (idempotencyKey?.trim()) {
    headers['Idempotency-Key'] = idempotencyKey.trim()
  }
  const { data } = await http.post<KnowledgeVersionDetailResponse>(
    `/api/v1/knowledge/versions/${encodeURIComponent(versionId)}/index-attempts`,
    {},
    { headers },
  )
  return data
}

export async function searchKnowledge(
  payload: KnowledgeSearchRequest,
): Promise<KnowledgeSearchResponse> {
  const { data } = await http.post<KnowledgeSearchResponse>('/api/v1/knowledge/search', payload)
  return data
}

export async function fetchKnowledgeClauseDetail(
  clauseVersionId: string,
): Promise<KnowledgeClauseDetailResponse> {
  const { data } = await http.get<KnowledgeClauseDetailResponse>(
    `/api/v1/knowledge/clauses/${encodeURIComponent(clauseVersionId)}`,
  )
  return data
}
