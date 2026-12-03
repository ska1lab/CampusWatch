import type { HealthResponse } from './health-parser'
import { buildHealthUrl, parseHealthResponse } from './health-parser'

export type { HealthResponse }

export function getHealthUrl(): string {
  const baseUrl = import.meta.env.VITE_API_BASE_URL || import.meta.env.VITE_SERVER_BASEURL
  return buildHealthUrl(baseUrl)
}

export function fetchHealth(): Promise<HealthResponse> {
  const url = getHealthUrl()
  return new Promise((resolve, reject) => {
    uni.request({
      url,
      method: 'GET',
      header: {
        Accept: 'application/json',
      },
      success: (res) => {
        if (res.statusCode < 200 || res.statusCode >= 300) {
          reject(new Error(`Health check failed with HTTP ${res.statusCode}`))
          return
        }
        try {
          resolve(parseHealthResponse(res.data))
        }
        catch (err) {
          reject(err instanceof Error ? err : new Error('Failed to parse health response'))
        }
      },
      fail: (err) => {
        reject(new Error(err.errMsg || 'Unable to reach backend'))
      },
    })
  })
}
