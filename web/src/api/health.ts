export type ServiceStatus = 'UP' | 'DEGRADED'
export type DatabaseStatus = 'UP' | 'DOWN'

export interface HealthResponse {
  status: ServiceStatus
  service: string
  timestamp: string
  database: DatabaseStatus
}

const DEFAULT_API_BASE_URL = 'http://localhost:8080'

export function getApiBaseUrl(): string {
  const configured = import.meta.env.VITE_API_BASE_URL as string | undefined
  return (configured?.trim() || DEFAULT_API_BASE_URL).replace(/\/+$/, '')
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

export async function fetchHealth(baseUrl = getApiBaseUrl()): Promise<HealthResponse> {
  const response = await fetch(`${baseUrl}/api/v1/health`, {
    method: 'GET',
    headers: {
      Accept: 'application/json',
    },
  })
  if (!response.ok) {
    throw new Error(`Health check failed with HTTP ${response.status}`)
  }
  const payload: unknown = await response.json()
  return parseHealthResponse(payload)
}
