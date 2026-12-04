import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { flushPromises, mount } from '@vue/test-utils'
import { createMemoryHistory, createRouter } from 'vue-router'
import { http, resetHttpAuth } from '@/api/http'
import {
  createKnowledgeSource,
  createKnowledgeVersion,
  fetchKnowledgeClauseDetail,
  fetchKnowledgeSources,
  retryKnowledgeVersionIndex,
  reviewKnowledgeVersion,
  searchKnowledge,
  uploadControlledFile,
  type FileAssetResponse,
  type KnowledgeClauseDetailResponse,
  type KnowledgeSearchResponse,
  type KnowledgeSourceItem,
  type KnowledgeSourceListResponse,
  type KnowledgeVersionDetailResponse,
} from '@/api/knowledge'
import { useAuthStore } from '@/stores/auth'
import KnowledgeView from '@/views/KnowledgeView.vue'

const EAST_ID = '11111111-1111-4111-8111-000000000001'
const ADMIN_ID = '22222222-2222-4222-8222-000000000002'
const FILE_ID = '33333333-3333-4333-8333-000000000001'
const SOURCE_ID = '44444444-4444-4444-8444-000000000001'
const VERSION_ID = '55555555-5555-4555-8555-000000000001'
const CLAUSE_VER_ID = '66666666-6666-4666-8666-000000000001'
const CLAUSE_ID = '77777777-7777-4777-8777-000000000001'
const CHUNK_ID = '88888888-8888-4888-8888-000000000001'

function sampleSource(status: 'DRAFT' | 'ACTIVE' = 'DRAFT'): KnowledgeSourceItem {
  return {
    sourceId: SOURCE_ID,
    sourceCode: 'FLOOD-EAST-PLAN',
    title: '东校区暴雨防汛应急预案',
    publisher: '校园安全保卫处',
    publicOrigin: '校务公开栏 · 2026 年修订版',
    summary: '防汛处置预案',
    createdBy: ADMIN_ID,
    createdAt: '2026-12-05T08:00:00Z',
    updatedAt: '2026-12-05T08:00:00Z',
    versions: [
      {
        versionId: VERSION_ID,
        edition: '2026.1',
        fileId: FILE_ID,
        originalFilename: 'east-campus-flood-plan-2026.md',
        status,
        indexStatus: 'READY',
        failureStep: null,
        scopeType: 'SPECIFIC_CAMPUSES',
        campuses: [{ id: EAST_ID, code: 'EAST', name: '东校区' }],
        validFrom: '2026-01-01T00:00:00Z',
        validUntil: null,
        clauseCount: 1,
        chunkCount: 1,
        version: status === 'ACTIVE' ? 2 : 1,
        createdAt: '2026-12-05T08:01:00Z',
      },
    ],
  }
}

function sampleVersionDetail(
  status: 'DRAFT' | 'ACTIVE' = 'DRAFT',
  indexStatus: 'READY' | 'FAILED' = 'READY',
): KnowledgeVersionDetailResponse {
  return {
    versionId: VERSION_ID,
    sourceId: SOURCE_ID,
    sourceCode: 'FLOOD-EAST-PLAN',
    sourceTitle: '东校区暴雨防汛应急预案',
    publisher: '校园安全保卫处',
    publicOrigin: '校务公开栏 · 2026 年修订版',
    edition: '2026.1',
    fileId: FILE_ID,
    originalFilename: 'east-campus-flood-plan-2026.md',
    mediaType: 'text/markdown',
    digest: 'a'.repeat(64),
    status,
    indexStatus,
    failureStep: indexStatus === 'FAILED' ? 'EMBED_CHUNKS' : null,
    failureMessage: indexStatus === 'FAILED' ? '模拟嵌入超时' : null,
    indexAttemptCount: indexStatus === 'FAILED' ? 1 : 2,
    scopeType: 'SPECIFIC_CAMPUSES',
    campuses: [{ id: EAST_ID, code: 'EAST', name: '东校区' }],
    validFrom: '2026-01-01T00:00:00Z',
    validUntil: null,
    changeSummary: '首次入库',
    supersedesVersionId: null,
    reviewedBy: status === 'ACTIVE' ? ADMIN_ID : null,
    reviewedAt: status === 'ACTIVE' ? '2026-12-05T08:05:00Z' : null,
    reviewReason: status === 'ACTIVE' ? '审核通过' : null,
    version: status === 'ACTIVE' ? 2 : 1,
    clauseCount: 1,
    chunkCount: 1,
    createdBy: ADMIN_ID,
    createdAt: '2026-12-05T08:01:00Z',
    updatedAt: '2026-12-05T08:05:00Z',
    clauses: [
      {
        clauseVersionId: CLAUSE_VER_ID,
        clauseId: CLAUSE_ID,
        clauseKey: 'ART-2',
        locator: '第2章 现场处置 > 第2条 东门地下通道积水警戒与抽排',
        clauseTitle: '第2条 东门地下通道积水警戒与抽排',
        originalText: '东门地下通道出现积水时应同步安排警戒封控与移动泵抽排两项协同任务。',
        materialRevision: 1,
        chunkCount: 1,
        validFrom: '2026-01-01T00:00:00Z',
        validUntil: null,
        withdrawnAt: null,
      },
    ],
  }
}

describe('Web S03 knowledge API & KnowledgeView', () => {
  const originalAdapter = http.defaults.adapter

  beforeEach(() => {
    setActivePinia(createPinia())
    resetHttpAuth()
  })

  afterEach(() => {
    http.defaults.adapter = originalAdapter
    vi.restoreAllMocks()
  })

  it('calls all S03 file and knowledge contract endpoints with Idempotency-Key headers', async () => {
    const capturedHeaders: Record<string, Record<string, unknown>> = {}

    http.defaults.adapter = async (config) => {
      const headersObj = config.headers?.toJSON
        ? config.headers.toJSON()
        : ((config.headers ?? {}) as Record<string, unknown>)
      capturedHeaders[`${config.method?.toUpperCase()} ${config.url}`] = headersObj

      if (config.url === '/api/v1/files' && config.method === 'post') {
        const resp: FileAssetResponse = {
          fileId: FILE_ID,
          uploaderId: ADMIN_ID,
          purpose: 'KNOWLEDGE_SOURCE',
          originalFilename: 'flood.md',
          mediaType: 'text/markdown',
          size: 42,
          digest: 'a'.repeat(64),
          validationStatus: 'PASSED',
          createdAt: '2026-12-05T08:00:00Z',
        }
        return { data: resp, status: 201, statusText: 'Created', headers: {}, config }
      }
      if (config.url === '/api/v1/knowledge/sources' && config.method === 'post') {
        return { data: sampleSource('DRAFT'), status: 201, statusText: 'Created', headers: {}, config }
      }
      if (config.url === '/api/v1/knowledge/sources' && config.method === 'get') {
        const list: KnowledgeSourceListResponse = {
          page: 1,
          size: 20,
          total: 1,
          items: [sampleSource('ACTIVE')],
        }
        return { data: list, status: 200, statusText: 'OK', headers: {}, config }
      }
      if (config.url === `/api/v1/knowledge/sources/${SOURCE_ID}/versions` && config.method === 'post') {
        return {
          data: sampleVersionDetail('DRAFT', 'FAILED'),
          status: 201,
          statusText: 'Created',
          headers: {},
          config,
        }
      }
      if (config.url === `/api/v1/knowledge/versions/${VERSION_ID}/index-attempts`) {
        return {
          data: sampleVersionDetail('DRAFT', 'READY'),
          status: 200,
          statusText: 'OK',
          headers: {},
          config,
        }
      }
      if (config.url === `/api/v1/knowledge/versions/${VERSION_ID}/reviews`) {
        return {
          data: sampleVersionDetail('ACTIVE', 'READY'),
          status: 200,
          statusText: 'OK',
          headers: {},
          config,
        }
      }
      if (config.url === '/api/v1/knowledge/search') {
        const resp: KnowledgeSearchResponse = {
          query: '积水抽排',
          asOf: '2026-12-05T08:10:00Z',
          effectiveCampusIds: [EAST_ID],
          total: 1,
          items: [
            {
              chunkId: CHUNK_ID,
              clauseVersionId: CLAUSE_VER_ID,
              clauseId: CLAUSE_ID,
              clauseKey: 'ART-2',
              versionId: VERSION_ID,
              edition: '2026.1',
              sourceId: SOURCE_ID,
              sourceCode: 'FLOOD-EAST-PLAN',
              sourceTitle: '东校区暴雨防汛应急预案',
              publisher: '校园安全保卫处',
              locator: '第2章 现场处置 > 第2条 东门地下通道积水警戒与抽排',
              clauseTitle: '第2条 东门地下通道积水警戒与抽排',
              snippet: '东门地下通道出现积水时应同步安排警戒封控与移动泵抽排两项协同任务。',
              startOffset: 0,
              endOffset: 34,
              score: 0.91,
              scopeType: 'SPECIFIC_CAMPUSES',
              campuses: [{ id: EAST_ID, code: 'EAST', name: '东校区' }],
              validFrom: '2026-01-01T00:00:00Z',
              validUntil: null,
              fileId: FILE_ID,
            },
          ],
        }
        return { data: resp, status: 200, statusText: 'OK', headers: {}, config }
      }
      if (config.url === `/api/v1/knowledge/clauses/${CLAUSE_VER_ID}`) {
        const detail: KnowledgeClauseDetailResponse = {
          clauseVersionId: CLAUSE_VER_ID,
          clauseId: CLAUSE_ID,
          clauseKey: 'ART-2',
          materialRevision: 1,
          locator: '第2章 现场处置 > 第2条 东门地下通道积水警戒与抽排',
          clauseTitle: '第2条 东门地下通道积水警戒与抽排',
          originalText: '东门地下通道出现积水时应同步安排警戒封控与移动泵抽排两项协同任务。',
          validFrom: '2026-01-01T00:00:00Z',
          validUntil: null,
          withdrawnAt: null,
          source: {
            sourceId: SOURCE_ID,
            sourceCode: 'FLOOD-EAST-PLAN',
            title: '东校区暴雨防汛应急预案',
            publisher: '校园安全保卫处',
            publicOrigin: '校务公开栏 · 2026 年修订版',
          },
          version: {
            versionId: VERSION_ID,
            edition: '2026.1',
            status: 'ACTIVE',
            indexStatus: 'READY',
            scopeType: 'SPECIFIC_CAMPUSES',
            campuses: [{ id: EAST_ID, code: 'EAST', name: '东校区' }],
            validFrom: '2026-01-01T00:00:00Z',
            validUntil: null,
            supersedesVersionId: null,
            fileId: FILE_ID,
            originalFilename: 'east-campus-flood-plan-2026.md',
            mediaType: 'text/markdown',
          },
          prevClause: null,
          nextClause: null,
          chunks: [{ chunkId: CHUNK_ID, ordinal: 0, startOffset: 0, endOffset: 34 }],
        }
        return { data: detail, status: 200, statusText: 'OK', headers: {}, config }
      }
      throw new Error(`Unexpected request: ${config.method} ${config.url}`)
    }

    const file = new File(['# 第1章\n正文'], 'flood.md', { type: 'text/markdown' })
    const uploaded = await uploadControlledFile(file, 'KNOWLEDGE_SOURCE', 'idem-file-1')
    expect(uploaded.fileId).toBe(FILE_ID)
    expect(capturedHeaders['POST /api/v1/files']?.['Idempotency-Key']).toBe('idem-file-1')

    const createdSource = await createKnowledgeSource(
      {
        sourceCode: 'FLOOD-EAST-PLAN',
        title: '东校区暴雨防汛应急预案',
        publisher: '校园安全保卫处',
        publicOrigin: '校务公开栏',
      },
      'idem-src-1',
    )
    expect(createdSource.sourceId).toBe(SOURCE_ID)

    const failedVersion = await createKnowledgeVersion(
      SOURCE_ID,
      {
        edition: '2026.1',
        fileId: FILE_ID,
        scopeType: 'SPECIFIC_CAMPUSES',
        campusIds: [EAST_ID],
      },
      'idem-ver-1',
    )
    expect(failedVersion.indexStatus).toBe('FAILED')
    expect(failedVersion.failureStep).toBe('EMBED_CHUNKS')

    const retried = await retryKnowledgeVersionIndex(VERSION_ID, 'idem-retry-1')
    expect(retried.indexStatus).toBe('READY')

    const approved = await reviewKnowledgeVersion(
      VERSION_ID,
      { decision: 'APPROVE', expectedVersion: 1, reason: '核验无误' },
      'idem-rev-1',
    )
    expect(approved.status).toBe('ACTIVE')

    const sourcesList = await fetchKnowledgeSources({ campusId: EAST_ID })
    expect(sourcesList.items).toHaveLength(1)

    const searchResp = await searchKnowledge({ query: '积水抽排', campusId: EAST_ID })
    expect(searchResp.items[0]?.clauseVersionId).toBe(CLAUSE_VER_ID)

    const clauseDetail = await fetchKnowledgeClauseDetail(CLAUSE_VER_ID)
    expect(clauseDetail.version.edition).toBe('2026.1')
  })

  it('supports template fill, source registration, failed index retry, and approval in KnowledgeView', async () => {
    const authStore = useAuthStore()
    authStore.accessToken = 'cw_admin_east'
    authStore.actor = {
      accountId: ADMIN_ID,
      login: 'admin.east',
      displayName: '李华（东校区值班管理员）',
      role: 'DUTY_ADMIN',
      homeCampus: { id: EAST_ID, code: 'EAST', name: '东校区', timeZone: 'Asia/Shanghai', directoryVersion: 1 },
      authorizedCampuses: [
        { id: EAST_ID, code: 'EAST', name: '东校区', timeZone: 'Asia/Shanghai', directoryVersion: 1 },
      ],
      entries: [],
      sessionExpiresAt: '2026-12-06T00:00:00Z',
    }
    authStore.managedCampuses = authStore.actor.authorizedCampuses
    authStore.selectedCampusId = EAST_ID
    authStore.initialized = true

    let versionStatus: 'DRAFT' | 'ACTIVE' = 'DRAFT'

    http.defaults.adapter = async (config) => {
      if (config.url === '/api/v1/knowledge/sources' && config.method === 'get') {
        const list: KnowledgeSourceListResponse = {
          page: 1,
          size: 50,
          total: 1,
          items: [sampleSource(versionStatus)],
        }
        return { data: list, status: 200, statusText: 'OK', headers: {}, config }
      }
      if (config.url === '/api/v1/knowledge/sources' && config.method === 'post') {
        return { data: sampleSource('DRAFT'), status: 201, statusText: 'Created', headers: {}, config }
      }
      if (config.url === '/api/v1/files' && config.method === 'post') {
        return {
          data: {
            fileId: FILE_ID,
            uploaderId: ADMIN_ID,
            purpose: 'KNOWLEDGE_SOURCE',
            originalFilename: 'east-campus-flood-plan-2026.md',
            mediaType: 'text/markdown',
            size: 100,
            digest: 'a'.repeat(64),
            validationStatus: 'PASSED',
            createdAt: '2026-12-05T08:00:00Z',
          },
          status: 201,
          statusText: 'Created',
          headers: {},
          config,
        }
      }
      if (config.url === `/api/v1/knowledge/sources/${SOURCE_ID}/versions`) {
        return {
          data: sampleVersionDetail('DRAFT', 'FAILED'),
          status: 201,
          statusText: 'Created',
          headers: {},
          config,
        }
      }
      if (config.url === `/api/v1/knowledge/versions/${VERSION_ID}/index-attempts`) {
        return {
          data: sampleVersionDetail('DRAFT', 'READY'),
          status: 200,
          statusText: 'OK',
          headers: {},
          config,
        }
      }
      if (config.url === `/api/v1/knowledge/versions/${VERSION_ID}/reviews`) {
        versionStatus = 'ACTIVE'
        return {
          data: sampleVersionDetail('ACTIVE', 'READY'),
          status: 200,
          statusText: 'OK',
          headers: {},
          config,
        }
      }
      throw new Error(`Unexpected request: ${config.method} ${config.url}`)
    }

    const router = createRouter({
      history: createMemoryHistory(),
      routes: [
        { path: '/knowledge', component: KnowledgeView },
        { path: '/login', component: { template: '<div />' } },
      ],
    })
    await router.push('/knowledge')
    await router.isReady()

    const wrapper = mount(KnowledgeView, {
      global: { plugins: [router] },
    })
    await flushPromises()

    // 1. Fill flood preplan template
    const tplBtn = wrapper
      .findAll('button')
      .find((b) => b.text().includes('公开防汛应急预案示例'))
    expect(tplBtn).toBeTruthy()
    await tplBtn!.trigger('click')
    await flushPromises()

    // 2. Upload & create version -> lands on review tab showing EMBED_CHUNKS failure
    const uploadBtn = wrapper
      .findAll('button')
      .find((b) => b.text().includes('上传文件并提交版本索引'))
    expect(uploadBtn).toBeTruthy()
    await uploadBtn!.trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('EMBED_CHUNKS')

    // 3. Retry indexing -> transitions to READY
    const retryBtn = wrapper.findAll('button').find((b) => b.text().includes('重试解析与索引'))
    expect(retryBtn).toBeTruthy()
    await retryBtn!.trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('重试索引成功')

    // 4. Approve version -> transitions to ACTIVE
    const approveBtn = wrapper.findAll('button').find((b) => b.text().includes('审核启用'))
    expect(approveBtn).toBeTruthy()
    await approveBtn!.trigger('click')
    await flushPromises()

    expect(wrapper.text()).toContain('已审核启用（ACTIVE）')
  })
})
