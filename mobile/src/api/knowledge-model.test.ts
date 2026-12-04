import { describe, expect, it } from 'vitest'
import {
  formatScopeBadge,
  formatScorePercent,
  isClauseApplicableToCampus,
  parseKnowledgeClauseDetail,
  parseKnowledgeSearchResponse,
  parseKnowledgeSourceListResponse,
} from './knowledge-model'

const EAST_ID = '11111111-1111-4111-8111-000000000001'
const WEST_ID = '11111111-1111-4111-8111-000000000002'
const FILE_ID = '33333333-3333-4333-8333-000000000001'
const SOURCE_ID = '44444444-4444-4444-8444-000000000001'
const VERSION_ID = '55555555-5555-4555-8555-000000000001'
const CLAUSE_VER_ID = '66666666-6666-4666-8666-000000000001'
const CLAUSE_ID = '77777777-7777-4777-8777-000000000001'
const CHUNK_ID = '88888888-8888-4888-8888-000000000001'

describe('mobile S03 knowledge-model pure TS logic', () => {
  it('parses public knowledge source catalog response', () => {
    const parsed = parseKnowledgeSourceListResponse({
      page: 1,
      size: 20,
      total: 1,
      items: [
        {
          sourceId: SOURCE_ID,
          sourceCode: 'FLOOD-EAST-PLAN',
          title: '东校区暴雨防汛应急预案',
          publisher: '校园安全保卫处',
          publicOrigin: '校务公开栏',
          summary: '防汛预案',
          createdBy: '22222222-2222-4222-8222-000000000002',
          createdAt: '2026-12-05T08:00:00Z',
          updatedAt: '2026-12-05T08:05:00Z',
          versions: [
            {
              versionId: VERSION_ID,
              edition: '2026.1',
              fileId: FILE_ID,
              originalFilename: 'flood.md',
              status: 'ACTIVE',
              indexStatus: 'READY',
              failureStep: null,
              scopeType: 'SPECIFIC_CAMPUSES',
              campuses: [{ id: EAST_ID, code: 'EAST', name: '东校区' }],
              validFrom: '2026-01-01T00:00:00Z',
              validUntil: null,
              clauseCount: 2,
              chunkCount: 2,
              version: 2,
              createdAt: '2026-12-05T08:01:00Z',
            },
          ],
        },
      ],
    })

    expect(parsed.total).toBe(1)
    expect(parsed.items[0]?.versions[0]?.edition).toBe('2026.1')
    expect(parsed.items[0]?.versions[0]?.campuses[0]?.code).toBe('EAST')
  })

  it('parses search hits and evaluates campus applicability accurately', () => {
    const search = parseKnowledgeSearchResponse({
      query: '东门地下通道积水警戒',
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
          snippet: '应同步安排警戒封控与移动泵抽排两项协同任务。',
          startOffset: 0,
          endOffset: 22,
          score: 0.892,
          scopeType: 'SPECIFIC_CAMPUSES',
          campuses: [{ id: EAST_ID, code: 'EAST', name: '东校区' }],
          validFrom: '2026-01-01T00:00:00Z',
          validUntil: null,
          fileId: FILE_ID,
        },
      ],
    })

    const hit = search.items[0]!
    expect(hit.locator).toContain('第2条')
    expect(formatScopeBadge(hit.scopeType, hit.campuses)).toBe('东校区')
    expect(formatScopeBadge('ALL_CAMPUSES', [])).toBe('全校通用')
    expect(isClauseApplicableToCampus(hit.scopeType, hit.campuses, EAST_ID)).toBe(true)
    expect(isClauseApplicableToCampus(hit.scopeType, hit.campuses, WEST_ID)).toBe(false)
    expect(isClauseApplicableToCampus('ALL_CAMPUSES', [], WEST_ID)).toBe(true)
    expect(formatScorePercent(hit.score)).toBe('89%')
  })

  it('parses clause detail with adjacent navigation and rejects malformed payloads', () => {
    const detail = parseKnowledgeClauseDetail({
      clauseVersionId: CLAUSE_VER_ID,
      clauseId: CLAUSE_ID,
      clauseKey: 'ART-2',
      materialRevision: 1,
      locator: '第2章 > 第2条',
      clauseTitle: '第2条 东门积水警戒',
      originalText: '应安排警戒封控与移动泵抽排两项协同任务。',
      validFrom: '2026-01-01T00:00:00Z',
      validUntil: null,
      withdrawnAt: null,
      source: {
        sourceId: SOURCE_ID,
        sourceCode: 'FLOOD-EAST-PLAN',
        title: '东校区暴雨防汛应急预案',
        publisher: '校园安全保卫处',
        publicOrigin: '校务公开栏',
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
        originalFilename: 'flood.md',
        mediaType: 'text/markdown',
      },
      prevClause: {
        clauseVersionId: '66666666-6666-4666-8666-000000000000',
        clauseKey: 'ART-1',
        locator: '第1章 > 第1条',
        clauseTitle: '第1条 预警与定级分离',
      },
      nextClause: null,
      chunks: [{ chunkId: CHUNK_ID, ordinal: 0, startOffset: 0, endOffset: 20 }],
    })

    expect(detail.prevClause?.clauseKey).toBe('ART-1')
    expect(detail.nextClause).toBeNull()
    expect(detail.chunks).toHaveLength(1)

    expect(() => parseKnowledgeClauseDetail({ bad: true })).toThrow()
  })
})
