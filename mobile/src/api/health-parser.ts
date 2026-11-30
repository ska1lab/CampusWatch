export type ServiceStatus = 'UP' | 'DEGRADED'
export type DatabaseStatus = 'UP' | 'DOWN'

export interface HealthResponse {
  status: ServiceStatus
  service: string
  timestamp: string
  database: DatabaseStatus
}

const DEFAULT_API_BASE_URL = 'http://localhost:8080'

export function buildHealthUrl(baseUrl?: string): string {
  const normalized = (baseUrl?.trim() || DEFAULT_API_BASE_URL).replace(/\/+$/, '')
  return `${normalized}/api/v1/health`
}

export function parseHealthResponse(raw: unknown): HealthResponse {
  if (!raw || typeof raw !== 'object') {
    throw new Error('Invalid health response payload')
  }
  const data = raw as Record<string, unknown>
  if (
    (data.status !== 'UP' && data.status !== 'DEGRADED') ||
    typeof data.service !== 'string' ||
    typeof data.timestamp !== 'string' ||
    (data.database !== 'UP' && data.database !== 'DOWN')
  ) {
    throw new Error('Health response does not match /api/v1/health contract')
  }
  return {
    status: data.status,
    service: data.service,
    timestamp: data.timestamp,
    database: data.database,
  }
}
