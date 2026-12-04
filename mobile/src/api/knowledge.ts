import type {
  KnowledgeClauseDetail,
  KnowledgeSearchResponse,
  KnowledgeSourceListResponse,
} from './knowledge-model'
import { MobileApiError } from './auth'
import { buildApiUrl, buildAuthHeaders, parseApiError } from './auth-model'
import {
  parseKnowledgeClauseDetail,
  parseKnowledgeSearchResponse,
  parseKnowledgeSourceListResponse,
} from './knowledge-model'

function getApiBaseUrl(): string | undefined {
  return import.meta.env.VITE_API_BASE_URL || import.meta.env.VITE_SERVER_BASEURL
}

function requestKnowledgeJson<T>(options: {
  path: string
  method: 'GET' | 'POST'
  token: string
  data?: Record<string, unknown>
  parser: (raw: unknown) => T
}): Promise<T> {
  const url = buildApiUrl(options.path, getApiBaseUrl())
  return new Promise((resolve, reject) => {
    uni.request({
      url,
      method: options.method,
      data: options.data,
      header: buildAuthHeaders(options.token),
      success: (res) => {
        if (res.statusCode < 200 || res.statusCode >= 300) {
          reject(new MobileApiError(parseApiError(res.data, res.statusCode)))
          return
        }
        try {
          resolve(options.parser(res.data))
        }
        catch (err) {
          reject(
            new MobileApiError({
              code: 'CONTRACT_MISMATCH',
              message: err instanceof Error ? err.message : '知识库响应格式不符合契约',
              statusCode: res.statusCode,
            }),
          )
        }
      },
      fail: (err) => {
        reject(
          new MobileApiError({
            code: 'NETWORK_ERROR',
            message: err.errMsg || '无法连接后端服务',
          }),
        )
      },
    })
  })
}

export function fetchMobileKnowledgeSources(
  token: string,
  campusId?: string | null,
  keyword?: string,
): Promise<KnowledgeSourceListResponse> {
  const params: string[] = ['page=1', 'size=30']
  if (campusId) {
    params.push(`campusId=${encodeURIComponent(campusId)}`)
  }
  if (keyword?.trim()) {
    params.push(`keyword=${encodeURIComponent(keyword.trim())}`)
  }
  return requestKnowledgeJson({
    path: `/api/v1/knowledge/sources?${params.join('&')}`,
    method: 'GET',
    token,
    parser: parseKnowledgeSourceListResponse,
  })
}

export function searchMobileKnowledge(
  token: string,
  query: string,
  campusId?: string | null,
  topK = 8,
): Promise<KnowledgeSearchResponse> {
  const body: Record<string, unknown> = {
    query: query.trim(),
    topK,
  }
  if (campusId) {
    body.campusId = campusId
  }
  return requestKnowledgeJson({
    path: '/api/v1/knowledge/search',
    method: 'POST',
    token,
    data: body,
    parser: parseKnowledgeSearchResponse,
  })
}

export function fetchMobileClauseDetail(
  token: string,
  clauseVersionId: string,
): Promise<KnowledgeClauseDetail> {
  return requestKnowledgeJson({
    path: `/api/v1/knowledge/clauses/${encodeURIComponent(clauseVersionId)}`,
    method: 'GET',
    token,
    parser: parseKnowledgeClauseDetail,
  })
}

export function getMobileFileDownloadUrl(fileId: string): string {
  return buildApiUrl(`/api/v1/files/${encodeURIComponent(fileId)}`, getApiBaseUrl())
}
